export function createReadingStore() {
  const readings = new Map();
  const listeners = new Map();
  const batchListeners = new Set();
  const key = (ip, address) => JSON.stringify([ip, address]);
  const markStale = (id, now) => {
    const reading = readings.get(id);
    if (!reading || reading.stale || now - reading.receivedAt < 5000) return;
    readings.set(id, { ...reading, stale: true });
    listeners.get(id)?.forEach((listener) => listener());
  };
  const publish = (ip, values) => {
    const changed = new Set();
    const now = performance.now();
    Object.entries(values).forEach(([address, value]) => {
      if (!value || value.value == null || !Number.isFinite(value.lastUpdateTime)) return;
      const id = key(ip, address);
      const previous = readings.get(id);
      if (previous && previous.lastUpdateTime > value.lastUpdateTime) return;
      // Cached samples may be sent repeatedly after recording stops.
      // Only an advancing sample timestamp proves that acquisition is still active.
      const freshSample = !previous || value.lastUpdateTime > previous.lastUpdateTime;
      const next = {
        actualValue: String(value.value),
        lastUpdateTime: value.lastUpdateTime,
        receivedAt: freshSample ? now : previous.receivedAt,
        stale: freshSample ? false : previous.stale
      };
      if (!freshSample && previous.actualValue === next.actualValue) return;
      readings.set(id, next);
      if (!previous || previous.actualValue !== next.actualValue || previous.stale !== next.stale) listeners.get(id)?.forEach((listener) => listener());
      if (!previous || previous.lastUpdateTime !== next.lastUpdateTime || previous.actualValue !== next.actualValue) changed.add(id);
    });
    if (changed.size) batchListeners.forEach((listener) => listener(changed));
  };
  return {
    key,
    startStaleChecks() {
      const timer = setInterval(() => {
        const now = performance.now();
        listeners.forEach((_, id) => markStale(id, now));
      }, 500);
      return () => clearInterval(timer);
    },
    get: (ip, address) => readings.get(key(ip, address)),
    subscribe(ip, address, listener) {
      const id = key(ip, address);
      markStale(id, performance.now());
      if (!listeners.has(id)) listeners.set(id, new Set());
      listeners.get(id).add(listener);
      return () => {
        const subscribers = listeners.get(id);
        subscribers?.delete(listener);
        if (!subscribers?.size) listeners.delete(id);
      };
    },
    subscribeBatch(listener) {
      batchListeners.add(listener);
      return () => batchListeners.delete(listener);
    },
    receive(message, sessions) {
      const payload = message.data;
      if (!payload || typeof payload !== 'object') return;
      const ips = Object.keys(sessions);
      const ip = payload.ip ?? message.ip ?? (ips.length === 1 ? ips[0] : null);
      if (!ip || !Object.prototype.hasOwnProperty.call(sessions, ip)) return;
      let values = payload.actualValues ?? payload;
      if (typeof values === 'string') {
        try {
          values = JSON.parse(values);
        } catch {
          return;
        }
      }
      if (values && typeof values === 'object' && !Array.isArray(values)) publish(ip, values);
    },
    seed(ip, schema) {
      const values = Object.create(null);
      const visit = (node) => {
        if (!node || typeof node !== 'object') return;
        if (node.memAddress && node.actualValue != null && Number.isFinite(node.lastUpdateTime)) {
          values[node.memAddress] = { value: node.actualValue, lastUpdateTime: node.lastUpdateTime };
        }
        Object.values(node).forEach(visit);
      };
      visit(schema);
      publish(ip, values);
    }
  };
}
