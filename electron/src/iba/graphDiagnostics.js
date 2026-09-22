const metrics = new Map();

export function recordGraphTiming(name, milliseconds) {
  if (!Number.isFinite(milliseconds)) return;
  const metric = metrics.get(name) || { count: 0, total: 0, max: -Infinity, last: 0 };
  metric.count += 1;
  metric.total += milliseconds;
  metric.max = Math.max(metric.max, milliseconds);
  metric.last = milliseconds;
  metrics.set(name, metric);
}

export function startGraphDiagnostics() {
  metrics.clear();
  const timer = setInterval(() => {
    if (!metrics.size) return;
    const report = Object.fromEntries(
      [...metrics].map(([name, metric]) => [
        name,
        {
          count: metric.count,
          averageMs: Math.round(metric.total / metric.count),
          maxMs: Math.round(metric.max),
          lastMs: Math.round(metric.last)
        }
      ])
    );
    console.log('[IBA timing — last 5 seconds]', report);
    metrics.clear();
  }, 5000);
  return () => {
    clearInterval(timer);
    metrics.clear();
  };
}
