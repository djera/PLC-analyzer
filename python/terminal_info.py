#!/usr/bin/env python3
import datetime
import gzip
import json
import os
import socketserver
import struct
import subprocess
import sys
import threading

CONFIG_PATH = '/etc/ledinek/terminal-info.conf'
DATA_DIR = os.path.expanduser('~/bom')


def load_config():
    config = {}
    with open(CONFIG_PATH) as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith('#') or '=' not in line:
                continue
            key, value = line.split('=', 1)
            config[key.strip()] = value.strip()
    return config


CONFIG = load_config()
API_KEY = CONFIG['api-key']
PORT = int(CONFIG.get('port', '17621'))

PLACEHOLDER_VALUES = {'not specified', 'default string'}


def run(cmd, timeout=5):
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout).stdout
    except Exception:
        return ''


def dmi_field(block, label):
    for line in block.splitlines():
        line = line.strip()
        if line.startswith(label + ':'):
            value = line[len(label) + 1:].strip()
            if not value or value.lower() in PLACEHOLDER_VALUES or value.lower().startswith('to be filled'):
                return None
            return value
    return None


def read_mac():
    iface = run(['bash', '-c', "ip -o -4 route show default | awk '{print $5; exit}'"]).strip()
    if not iface:
        return None
    try:
        with open('/sys/class/net/%s/address' % iface) as f:
            return f.read().strip() or None
    except Exception:
        return None


def read_hardware():
    system_block = run(['sudo', '-n', 'dmidecode', '-t', 'system'])
    bios_block = run(['sudo', '-n', 'dmidecode', '-t', 'bios'])
    data = {
        'manufacturer': dmi_field(system_block, 'Manufacturer'),
        'model': dmi_field(system_block, 'Product Name'),
        'hardwareVersion': dmi_field(system_block, 'Version'),
        'serialNumber': dmi_field(system_block, 'Serial Number'),
        'firmwareVersion': dmi_field(bios_block, 'Version'),
        'macAddress': read_mac(),
    }
    return {k: v for k, v in data.items() if v}


def read_os():
    info = {}
    try:
        with open('/etc/os-release') as f:
            for line in f:
                line = line.strip()
                if not line or '=' not in line:
                    continue
                key, value = line.split('=', 1)
                info[key] = value.strip('"')
    except Exception:
        pass
    kernel = run(['uname', '-r']).strip()
    data = {
        'distro': info.get('NAME'),
        'version': info.get('VERSION_ID'),
        'prettyName': info.get('PRETTY_NAME'),
        'kernel': kernel or None,
    }
    return {k: v for k, v in data.items() if v}


def parse_apt_policy(output):
    """Maps each package name to its installed version's repo origin line, if any."""
    origins = {}
    lines = output.splitlines()
    i, n = 0, len(lines)
    current_pkg = None
    while i < n:
        line = lines[i]
        if line and not line[0].isspace() and line.rstrip().endswith(':'):
            current_pkg = line.rstrip()[:-1]
            i += 1
            continue
        if current_pkg is not None and line.startswith(' ***'):
            origin = None
            j = i + 1
            while j < n and lines[j].startswith('        '):
                source_line = lines[j].strip()
                if '/var/lib/dpkg/status' not in source_line and origin is None:
                    parts = source_line.split(None, 1)
                    if len(parts) == 2:
                        origin = parts[1]
                j += 1
            origins[current_pkg] = origin
            i = j
            continue
        i += 1
    return origins


def read_packages():
    dpkg_output = run(['dpkg-query', '-W', '-f=${Package}\t${Version}\t${Architecture}\n'], timeout=15)
    entries = []
    for line in dpkg_output.splitlines():
        parts = line.split('\t')
        if len(parts) == 3:
            entries.append({'name': parts[0], 'version': parts[1], 'arch': parts[2]})

    names = [entry['name'] for entry in entries]
    policy_output = run(['apt-cache', 'policy'] + names, timeout=60) if names else ''
    origins = parse_apt_policy(policy_output)

    packages = [
        {'name': e['name'], 'version': e['version'], 'arch': e['arch'], 'source': 'apt', 'origin': origins.get(e['name'])}
        for e in entries
    ]

    snap_lines = run(['snap', 'list'], timeout=10).splitlines()
    for line in snap_lines[1:]:
        fields = line.split()
        if len(fields) >= 5:
            packages.append({
                'name': fields[0],
                'version': fields[1],
                'arch': None,
                'source': 'snap',
                'origin': '%s / %s' % (fields[3], fields[4]),
            })
    return packages


COMMANDS = {
    'hardware': read_hardware,
    'os': read_os,
    'packages': read_packages,
}


def data_path(command):
    return os.path.join(DATA_DIR, command + '.json')


def history_dir():
    return os.path.join(DATA_DIR, 'history')


LOCKS = {name: threading.Lock() for name in COMMANDS}


def is_generating(command):
    return LOCKS[command].locked()


def archive_existing(command, path):
    """Moves the current stored file aside before it gets overwritten, so each refresh keeps
    the prior snapshot instead of discarding it (CRA support-period audit trail)."""
    try:
        with open(path) as f:
            stored = json.load(f)
        generated_at = stored.get('generatedAt', 'unknown').replace(':', '-')
        os.makedirs(history_dir(), exist_ok=True)
        os.replace(path, os.path.join(history_dir(), '%s-%s.json' % (command, generated_at)))
    except Exception:
        pass


def read_stored_or_generate(command, handler, force):
    path = data_path(command)
    if not force and os.path.exists(path):
        with open(path) as f:
            stored = json.load(f)
        return stored['data'], stored['generatedAt'], True
    with LOCKS[command]:
        if not force and os.path.exists(path):
            with open(path) as f:
                stored = json.load(f)
            return stored['data'], stored['generatedAt'], True
        if force and os.path.exists(path):
            archive_existing(command, path)
        data = handler()
        generated_at = datetime.datetime.utcnow().strftime('%Y-%m-%dT%H:%M:%SZ')
        os.makedirs(DATA_DIR, exist_ok=True)
        with open(path, 'w') as f:
            json.dump({'generatedAt': generated_at, 'data': data}, f)
        return data, generated_at, False


def warm_up():
    """On startup, generate anything not already stored, in the background, so the frontend
    finds data ready (or already in progress) rather than idle and never-generated."""
    for name, handler in COMMANDS.items():
        if not os.path.exists(data_path(name)):
            threading.Thread(target=read_stored_or_generate, args=(name, handler, False), daemon=True).start()


class Handler(socketserver.StreamRequestHandler):
    timeout = 5

    def handle(self):
        try:
            line = self.rfile.readline(1024).decode('utf-8', 'replace').strip()
        except Exception:
            return
        key, _, rest = line.partition(' ')
        parts = rest.split()
        command = parts[0] if parts else ''
        mode = parts[1] if len(parts) > 1 else ''
        if key != API_KEY:
            self._reply({'ok': False, 'error': 'unauthorized'})
            return
        handler = COMMANDS.get(command)
        if handler is None:
            self._reply({'ok': False, 'error': 'unknown command'})
            return
        try:
            if mode == 'check':
                path = data_path(command)
                exists = os.path.exists(path)
                response = {'ok': True, 'command': command, 'exists': exists, 'generating': is_generating(command)}
                if exists:
                    with open(path) as f:
                        stored = json.load(f)
                    response['data'] = stored['data']
                    response['generatedAt'] = stored['generatedAt']
                    response['alreadyStored'] = True
                self._reply(response)
                return
            data, generated_at, already_stored = read_stored_or_generate(command, handler, mode == 'refresh')
            self._reply({'ok': True, 'command': command, 'exists': True, 'data': data, 'generatedAt': generated_at, 'alreadyStored': already_stored})
        except Exception as e:
            self._reply({'ok': False, 'error': str(e)})

    def _reply(self, payload):
        try:
            body = gzip.compress(json.dumps(payload).encode('utf-8'))
            self.wfile.write(struct.pack('>I', len(body)))
            self.wfile.write(body)
        except Exception:
            pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == '__main__':
    warm_up()
    try:
        with Server(('0.0.0.0', PORT), Handler) as server:
            server.serve_forever()
    except KeyboardInterrupt:
        sys.exit(0)
