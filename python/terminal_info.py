#!/usr/bin/env python3
import json
import socketserver
import subprocess
import sys

CONFIG_PATH = '/etc/ledinek/terminal-info.conf'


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


def run(cmd):
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=5).stdout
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


def read_hardware():
    system_block = run(['sudo', '-n', 'dmidecode', '-t', 'system'])
    bios_block = run(['sudo', '-n', 'dmidecode', '-t', 'bios'])
    data = {
        'manufacturer': dmi_field(system_block, 'Manufacturer'),
        'model': dmi_field(system_block, 'Product Name'),
        'hardwareVersion': dmi_field(system_block, 'Version'),
        'serialNumber': dmi_field(system_block, 'Serial Number'),
        'firmwareVersion': dmi_field(bios_block, 'Version'),
    }
    return {k: v for k, v in data.items() if v}


# Add more commands here later (os, packages, ...) for CRA vulnerability checks.
COMMANDS = {
    'hardware': read_hardware,
}


class Handler(socketserver.StreamRequestHandler):
    timeout = 5

    def handle(self):
        try:
            line = self.rfile.readline(1024).decode('utf-8', 'replace').strip()
        except Exception:
            return
        key, _, command = line.partition(' ')
        command = command.strip()
        if key != API_KEY:
            self._reply({'ok': False, 'error': 'unauthorized'})
            return
        handler = COMMANDS.get(command)
        if handler is None:
            self._reply({'ok': False, 'error': 'unknown command'})
            return
        try:
            self._reply({'ok': True, 'command': command, 'data': handler()})
        except Exception as e:
            self._reply({'ok': False, 'error': str(e)})

    def _reply(self, payload):
        try:
            self.wfile.write((json.dumps(payload) + '\n').encode('utf-8'))
        except Exception:
            pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == '__main__':
    try:
        with Server(('0.0.0.0', PORT), Handler) as server:
            server.serve_forever()
    except KeyboardInterrupt:
        sys.exit(0)
