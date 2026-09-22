import { recordGraphTiming } from './graphDiagnostics';

export function createReadingStore() {
  const readings = new Map();
  const listeners = new Map();
  const displayedReadings = new Map();
  const pendingNotifications = new Set();
  const fastListeners = new Map();
  const fastDisplayed = new Map();
  const fastPending = new Set();
  const batchListeners = new Set();
  const key = (ip, address) => JSON.stringify([ip, address]);
  const markStale = (id, now) => {
    const reading = readings.get(id);
    if (!reading || reading.stale || now - reading.receivedAt < 5000) return;
    readings.set(id, { ...reading, stale: true });
    if (listeners.has(id)) pendingNotifications.add(id);
    if (fastListeners.has(id)) fastPending.add(id);
  };
  const publish = (ip, values, live = false) => {
    const changed = new Set();
    const now = performance.now();
    const wallTime = Date.now();
    Object.entries(values).forEach(([address, value]) => {
      if (!value || value.value == null || !Number.isFinite(value.lastUpdateTime)) return;
      const id = key(ip, address);
      const previous = readings.get(id);
      if (previous && previous.lastUpdateTime > value.lastUpdateTime) return;
      // Cached samples may be sent repeatedly after recording stops.
      // Only an advancing sample timestamp proves that acquisition is still active.
      const freshSample = !previous || value.lastUpdateTime > previous.lastUpdateTime;
      if (live && freshSample) recordGraphTiming(`receiptAge:${ip}`, wallTime - value.lastUpdateTime);
      const next = {
        actualValue: String(value.value),
        lastUpdateTime: value.lastUpdateTime,
        receivedAt: freshSample ? now : previous.receivedAt,
        stale: freshSample ? false : previous.stale
      };
      if (!freshSample && previous.actualValue === next.actualValue) return;
      readings.set(id, next);
      if (listeners.has(id)) pendingNotifications.add(id);
      if (fastListeners.has(id)) fastPending.add(id);
      if (!previous || previous.lastUpdateTime !== next.lastUpdateTime || previous.actualValue !== next.actualValue) changed.add(id);
    });
    if (changed.size) batchListeners.forEach((listener) => listener(changed));
  };
  return {
    key,
    startStaleChecks() {
      let lastStaleCheck = performance.now();
      let lastNormalRefresh = lastStaleCheck;
      const timer = setInterval(() => {
        const now = performance.now();
        if (now - lastStaleCheck >= 500) {
          listeners.forEach((_, id) => markStale(id, now));
          fastListeners.forEach((_, id) => markStale(id, now));
          lastStaleCheck = now;
        }
        const fast = [...fastPending];
        fastPending.clear();
        fast.forEach((id) => {
          if (!fastListeners.has(id)) return;
          const reading = readings.get(id);
          const displayed = fastDisplayed.get(id);
          if (reading?.actualValue === displayed?.actualValue && reading?.stale === displayed?.stale) return;
          fastDisplayed.set(id, reading);
          fastListeners.get(id).forEach((listener) => listener());
        });
        if (now - lastNormalRefresh < 100) return;
        lastNormalRefresh = now;
        const pending = [...pendingNotifications];
        pendingNotifications.clear();
        pending.forEach((id) => {
          if (!listeners.has(id)) return;
          const reading = readings.get(id);
          const displayed = displayedReadings.get(id);
          if (reading?.actualValue === displayed?.actualValue && reading?.stale === displayed?.stale) return;
          displayedReadings.set(id, reading);
          listeners.get(id)?.forEach((listener) => listener());
        });
      }, 20);
      return () => {
        clearInterval(timer);
        pendingNotifications.clear();
        fastPending.clear();
      };
    },
    get: (ip, address) => readings.get(key(ip, address)),
    getFastDisplay: (ip, address) => {
      const id = key(ip, address);
      return fastDisplayed.has(id) ? fastDisplayed.get(id) : readings.get(id);
    },
    subscribeFast(ip, address, listener) {
      const id = key(ip, address);
      markStale(id, performance.now());
      if (!fastListeners.has(id)) {
        fastListeners.set(id, new Set());
        fastDisplayed.set(id, readings.get(id));
      }
      fastListeners.get(id).add(listener);
      return () => {
        const subscribers = fastListeners.get(id);
        subscribers?.delete(listener);
        if (!subscribers?.size) {
          fastListeners.delete(id);
          fastDisplayed.delete(id);
          fastPending.delete(id);
        }
      };
    },
    getDisplay: (ip, address) => {
      const id = key(ip, address);
      return displayedReadings.has(id) ? displayedReadings.get(id) : readings.get(id);
    },
    subscribe(ip, address, listener) {
      const id = key(ip, address);
      markStale(id, performance.now());
      if (!listeners.has(id)) {
        listeners.set(id, new Set());
        displayedReadings.set(id, readings.get(id));
      }
      listeners.get(id).add(listener);
      return () => {
        const subscribers = listeners.get(id);
        subscribers?.delete(listener);
        if (!subscribers?.size) {
          listeners.delete(id);
          displayedReadings.delete(id);
          pendingNotifications.delete(id);
        }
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
      if (values && typeof values === 'object' && !Array.isArray(values)) publish(ip, values, true);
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
