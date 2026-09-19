// Adapted from the supplied iba_py/iba.py (ZisIsNotZis/iba.py, AGPL-3.0).
// Legacy PDA2 subset only; retains the source's experimental offset encoding.
// Unlike the Python source, RLE preserves sample counts and leading false BOOLs.
const MAGIC = [0x50, 0x44, 0x41, 0x32, 0x3e, 0xc2, 0x8f, 0x9d];
const encoder = new TextEncoder();
const decoder = new TextDecoder();

function integer(value, min, max, label) {
  if (!Number.isInteger(value) || value < min || value > max) throw new RangeError(`Invalid ${label}`);
}

/** Decode an encoded offset. Use BigInt (not Number) for the 64-bit input. */
export function decadr(encoded) {
  if (typeof encoded === 'number' && !Number.isSafeInteger(encoded)) throw new RangeError('Use BigInt for encoded offsets');
  const bits = BigInt(encoded);
  if (bits < 0n || bits > 0xffffffffffffffffn) throw new RangeError('Invalid encoded offset');
  const b = Array.from({ length: 8 }, (_, index) => Number((bits >> BigInt(index * 8)) & 255n));
  return (b[6] ^ b[0]) | ((b[5] ^ b[4] ^ b[3]) << 8) | ((b[7] ^ b[1]) << 16);
}

/** This source format supports 24-bit channel offsets, not full 32-bit offsets. */
export function encadr(address, b7 = 0, b6 = 3, b5 = 72, b4 = 97) {
  integer(address, 0, 0xffffff, 'channel offset');
  [b7, b6, b5, b4].forEach((byte) => integer(byte, 0, 255, 'offset byte'));
  const middle = ((address >>> 8) & 255) ^ b5 ^ b4;
  return [(address & 255) ^ b6, (address >>> 16) ^ b7, middle, middle, b4, b5, b6, b7].reduce((bits, byte, index) => bits | (BigInt(byte) << BigInt(index * 8)), 0n);
}

/** Yield chunks of [repeatCount, value] pairs, preserving Boolean types. */
export function* encrle(values, maxrun = 255, maxchunk = 5000) {
  integer(maxrun, 1, 255, 'maximum run');
  integer(maxchunk, 1, 65535, 'maximum chunk');
  let chunk = [];
  let count = 0;
  let previous;
  for (const value of values) {
    if (count && (value !== previous || count === maxrun)) {
      chunk.push([count, previous]);
      if (chunk.length === maxchunk) {
        yield chunk;
        chunk = [];
      }
      count = 0;
    }
    previous = value;
    count += 1;
  }
  if (count) chunk.push([count, previous]);
  if (chunk.length) yield chunk;
}

function startTime(begin) {
  // ISO strings retain their written wall-clock time, as datetime.strftime does.
  if (typeof begin === 'string') {
    const match = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(begin);
    if (!match || !Number.isFinite(Date.parse(begin))) throw new TypeError('Invalid start time');
    return `${match[3]}.${match[2]}.${match[1]} ${match[4] || '00'}:${match[5] || '00'}:${match[6] || '00'}`;
  }
  const date = begin == null ? new Date() : begin;
  if (!(date instanceof Date) || !Number.isFinite(date.getTime())) throw new TypeError('Expected ISO string or Date');
  const pad = (value) => String(value).padStart(2, '0');
  return `${pad(date.getDate())}.${pad(date.getMonth() + 1)}.${date.getFullYear()} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** Encode equal-length numeric/Boolean channels. interval is seconds.
 * enc(begin, interval, channels) -> Uint8Array; no filesystem or download side effects.
 * channels may be a Map (preserves all name ordering) or a plain object.
 */
export function enc(begin, interval, chVals) {
  if (!Number.isFinite(interval) || interval <= 0) throw new RangeError('Interval must be positive seconds');
  const entries = chVals instanceof Map ? [...chVals] : Object.entries(chVals || {});
  if (!entries.length) throw new RangeError('At least one channel is required');
  let frames;
  const channels = entries
    .map(([name, samples], index) => {
      if (typeof name !== 'string' || !name.length || /[\r\n\0]/.test(name)) throw new TypeError('Invalid channel name');
      const values = Array.from(samples);
      if (!values.length || (frames !== undefined && frames !== values.length)) throw new RangeError('Channels must have equal nonzero sample counts');
      frames = values.length;
      const digital = typeof values[0] === 'boolean';
      if (!values.every((value) => (digital ? typeof value === 'boolean' : typeof value === 'number' && Number.isFinite(value) && Number.isFinite(Math.fround(value)))))
        throw new TypeError('Use homogeneous Boolean or finite float32 channels');
      return { name, digital, id: (index + (index & 0xffe0)) | (digital ? 32 : 0), chunks: [...encrle(values)] };
    })
    .sort((a, b) => Number(a.digital) - Number(b.digital));
  let offset = 32;
  channels.forEach((channel) => {
    channel.address = offset;
    encadr(offset); // Fail explicitly when this format's offset limit is exceeded.
    channel.chunks.forEach((chunk) => {
      offset += 6 + chunk.length * (channel.digital ? 2 : 5);
    });
  });
  integer(offset, 32, 0xffffffff, 'metadata offset');
  let metadata = `beginheader:\r\nstarttime:${startTime(begin)}.0000\r\nclk:${interval}\r\nibaFiles:3.2\r\ntyp:${
    channels.every((channel) => channel.digital) ? 'int16' : 'real'
  }\r\nframes:${frames}\r\nendheader:\r\n`;
  channels.forEach((channel) => {
    metadata += `beginchannel:${channel.id}\r\nname:${channel.name}\r\nchannel_offset:O${encadr(channel.address).toString(16)}\r\n${channel.digital ? 'digchannel:\r\n' : ''}endchannel:\r\n`;
  });
  const text = encoder.encode(metadata);
  const bytes = new Uint8Array(offset + text.length);
  bytes.set(MAGIC);
  const view = new DataView(bytes.buffer);
  view.setUint32(8, offset, true);
  let position = 32;
  channels.forEach((channel) =>
    channel.chunks.forEach((chunk, index) => {
      view.setUint16(position, chunk.length, true);
      view.setUint32(position + 2, index + 1 < channel.chunks.length ? position + 6 + chunk.length * (channel.digital ? 2 : 5) : 0, true);
      position += 6;
      chunk.forEach(([count, value]) => {
        bytes[position++] = count;
        if (channel.digital) bytes[position++] = value ? 0xc0 : 0x40;
        else {
          view.setFloat32(position, value, true);
          position += 4;
        }
      });
    })
  );
  bytes.set(text, offset);
  return bytes;
}

/** Decode this PDA2 subset to { begin: Date, interval, chVals }. */
export function dec(input) {
  const bytes = input instanceof ArrayBuffer ? new Uint8Array(input) : input;
  if (!(bytes instanceof Uint8Array) || bytes.length < 32 || !MAGIC.every((byte, index) => bytes[index] === byte)) throw new TypeError('Invalid PDA2 file');
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const offset = view.getUint32(8, true);
  if (offset < 32 || offset >= bytes.length) throw new RangeError('Invalid metadata offset');
  const metadata = decoder.decode(bytes.subarray(offset));
  const time = /starttime:(\d{2})\.(\d{2})\.(\d{4}) (\d{2}):(\d{2}):(\d{2})/.exec(metadata);
  const interval = Number(/\r\nclk:([^\r\n]+)/.exec(metadata)?.[1]);
  if (!time || !Number.isFinite(interval) || interval <= 0) throw new TypeError('Invalid metadata');
  const begin = new Date(`${time[3]}-${time[2]}-${time[1]}T${time[4]}:${time[5]}:${time[6]}`);
  const chVals = Object.create(null);
  for (const section of metadata.split('beginchannel:').slice(1)) {
    const name = /\r\nname:([^\r\n]+)/.exec(section)?.[1];
    const address = /\r\nchannel_offset:O([\da-f]+)/i.exec(section)?.[1];
    if (!name || !address || Object.prototype.hasOwnProperty.call(chVals, name)) throw new TypeError('Invalid channel metadata');
    const digital = section.includes('\r\ndigchannel:');
    let next = decadr(BigInt(`0x${address}`));
    const values = [];
    const visited = new Set();
    while (next) {
      if (visited.has(next) || next < 32 || next + 6 > offset) throw new RangeError('Invalid chunk pointer');
      visited.add(next);
      const count = view.getUint16(next, true);
      let position = next + 6;
      next = view.getUint32(next + 2, true);
      if (position + count * (digital ? 2 : 5) > offset) throw new RangeError('Truncated chunk');
      for (let i = 0; i < count; i += 1) {
        const repeats = bytes[position++];
        const value = digital ? bytes[position] === 0xc0 : view.getFloat32(position, true);
        position += digital ? 1 : 4;
        for (let repeat = 0; repeat < repeats; repeat += 1) values.push(value);
      }
    }
    chVals[name] = values;
  }
  return { begin, interval, chVals };
}
