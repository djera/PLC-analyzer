import { memo, useEffect, useRef, useState, useCallback } from 'react';
import MonitoringGraphsPanel from './MonitoringGraphsPanel';
import { GRAPH_REFRESH_MS } from './graphTiming';
import { recordGraphTiming } from './graphDiagnostics';

const toGraphValue = (value) => {
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  if (typeof value === 'boolean') return value ? 1 : 0;
  if (typeof value === 'string' && value.trim().toLowerCase() === 'true') return 1;
  if (typeof value === 'string' && value.trim().toLowerCase() === 'false') return 0;
  if (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) return Number(value);
  return null;
};

const getGraphId = (source) => {
  let hash = 0;
  for (let index = 0; index < source.length; index += 1) hash = (hash * 31 + source.charCodeAt(index)) | 0;
  return `graph_${Math.abs(hash)}`;
};

const DEFAULT_GRAPH_WINDOW_MS = 10 * 1000;
const MAX_GRAPH_HISTORY_MS = 60 * 1000;
const createGraphPoint = (value, time) => (Number.isFinite(time) ? { time, value: toGraphValue(value) } : null);
const appendGraphPoint = (history, point) => {
  if (!point) return history;
  if (!history.length || point.time > history[history.length - 1].time) return [...history, point];
  const existing = history.find((entry) => entry.time === point.time);
  if (existing && existing.value === point.value) return history;
  return [...history.filter((entry) => entry.time !== point.time), point].sort((a, b) => a.time - b.time);
};

const trimGraphHistory = (graphs, now, windowMs = DEFAULT_GRAPH_WINDOW_MS) => {
  const cutoff = now - Math.min(windowMs, MAX_GRAPH_HISTORY_MS);
  let changed = false;
  const trimmed = graphs.map((graph) => {
    const firstVisible = graph.history.findIndex((point) => point.time >= cutoff);
    const keepFrom = firstVisible < 0 ? graph.history.length : firstVisible;
    if (keepFrom === 0) return graph;
    changed = true;
    return { ...graph, history: graph.history.slice(keepFrom) };
  });
  return changed ? trimmed : graphs;
};

const expandGraphDomain = (domain, value) => {
  if (!Number.isFinite(value) || (value >= domain[0] && value <= domain[1])) return domain;
  const padding = Math.max(domain[1] - domain[0], Math.abs(value), 2) * 0.1;
  return [value < domain[0] ? value - padding : domain[0], value > domain[1] ? value + padding : domain[1]];
};

const createObjectGraph = (groupId, item, readingStore) => {
  const reading = readingStore?.get(item.keyPath[0], item.value?.memAddress) ?? item.value;
  const initialValue = toGraphValue(reading?.actualValue);
  return {
    id: getGraphId(`${groupId}:${item.pathKey}`),
    groupId,
    objectPathKey: item.pathKey,
    pathKey: item.pathKey,
    keyPath: item.keyPath,
    memAddress: item.value?.memAddress,
    path: item.path,
    label: item.label || item.path,
    sourceValue: initialValue,
    latestValue: initialValue,
    graphable: initialValue !== null,
    isBoolean: String(item.value?.type).trim().toUpperCase() === 'BOOL',
    yDomain: expandGraphDomain([0, 2], initialValue),
    history: appendGraphPoint([], createGraphPoint(initialValue, reading?.lastUpdateTime))
  };
};

function LiveMonitoringGraphs({ groups, readingStore, visible }) {
  const [graphs, setGraphs] = useState([]);
  const [limitGraphHistory, setLimitGraphHistory] = useState(true);
  const [graphWindowMs, setGraphWindowMs] = useState(DEFAULT_GRAPH_WINDOW_MS);
  const historyWindowMs = Math.min(graphWindowMs, MAX_GRAPH_HISTORY_MS);
  const historyWindowRef = useRef(historyWindowMs);
  historyWindowRef.current = historyWindowMs;
  const graphAddressesRef = useRef(new Set());
  graphAddressesRef.current = new Set(graphs.map((graph) => readingStore.key(graph.keyPath[0], graph.memAddress)));
  useEffect(() => {
    const pending = new Map();
    const unsubscribe = readingStore.subscribeBatch((changed) => {
      changed.forEach((key) => {
        if (!graphAddressesRef.current.has(key)) return;
        const [ip, address] = JSON.parse(key);
        const reading = readingStore.get(ip, address);
        const cutoff = Date.now() - historyWindowMs;
        if (!reading || reading.lastUpdateTime < cutoff) return;
        const samples = (pending.get(key) || []).filter((sample) => sample.lastUpdateTime >= cutoff);
        samples.push(reading);
        pending.set(key, samples);
      });
    });
    const timer = setInterval(() => {
      if (!pending.size) return;
      const batch = new Map(pending);
      pending.clear();
      const batchTime = performance.now();
      batch.forEach((samples) => samples.forEach((reading) => recordGraphTiming('receiptToBatch', batchTime - reading.receivedAt)));
      setGraphs((current) => {
        const now = Date.now();
        const cutoff = now - historyWindowMs;
        let updated = false;
        const next = current.map((graph) => {
          const samples = batch.get(readingStore.key(graph.keyPath[0], graph.memAddress));
          if (!samples?.length) return graph;
          updated = true;
          const points = new Map(graph.history.filter((point) => point.time >= cutoff).map((point) => [point.time, point]));
          let yDomain = graph.yDomain;
          samples.forEach((reading) => {
            const value = toGraphValue(reading.actualValue);
            const point = createGraphPoint(value, reading.lastUpdateTime);
            if (point && point.time >= cutoff) points.set(point.time, point);
            yDomain = expandGraphDomain(yDomain, value);
          });
          const latestValue = toGraphValue(samples[samples.length - 1].actualValue);
          const history = [...points.values()].sort((a, b) => a.time - b.time);
          return { ...graph, sourceValue: latestValue, latestValue, graphable: latestValue !== null, yDomain, history };
        });
        return trimGraphHistory(updated ? next : current, now, historyWindowMs);
      });
    }, GRAPH_REFRESH_MS);
    return () => {
      unsubscribe();
      clearInterval(timer);
      pending.clear();
    };
  }, [readingStore, historyWindowMs]);

  useEffect(() => {
    const trim = () => setGraphs((current) => trimGraphHistory(current, Date.now(), historyWindowMs));
    trim();
    // Expire samples even when acquisition stops or the viewport does not follow live time.
    const timer = setInterval(trim, 250);
    return () => clearInterval(timer);
  }, [historyWindowMs]);

  useEffect(() => {
    setGraphs((current) =>
      trimGraphHistory(
        groups
          .filter((group) => group.expanded)
          .flatMap((group) =>
            group.objects
              .filter((item) => item.subgroupId)
              .map((item) => {
                const graph = current.find((entry) => entry.groupId === group.id && entry.objectPathKey === item.pathKey);
                if (!graph) return createObjectGraph(group.id, item, readingStore);
                const reading = readingStore.get(item.keyPath[0], item.value?.memAddress) ?? item.value;
                const latestValue = toGraphValue(reading?.actualValue);
                const point = createGraphPoint(latestValue, reading?.lastUpdateTime);
                return {
                  ...graph,
                  memAddress: item.value?.memAddress,
                  sourceValue: latestValue,
                  latestValue,
                  graphable: latestValue !== null,
                  isBoolean: String(item.value?.type).trim().toUpperCase() === 'BOOL',
                  yDomain: expandGraphDomain(graph.yDomain, latestValue),
                  history: appendGraphPoint(graph.history, point)
                };
              })
          ),
        Date.now(),
        historyWindowRef.current
      )
    );
  }, [groups, readingStore]);

  const refreshGroupGraphs = useCallback(() => {
    setGraphs((current) =>
      trimGraphHistory(
        groups
          .filter((group) => group.expanded)
          .flatMap((group) =>
            group.objects
              .filter((item) => item.subgroupId)
              .map((item) => current.find((graph) => graph.groupId === group.id && graph.objectPathKey === item.pathKey) || createObjectGraph(group.id, item, readingStore))
          ),
        Date.now(),
        historyWindowMs
      )
    );
  }, [groups, readingStore, historyWindowMs]);

  if (!visible) return null;
  return (
    <MonitoringGraphsPanel
      graphs={graphs}
      groups={groups}
      limitHistory={limitGraphHistory}
      windowMs={graphWindowMs}
      onWindowChange={setGraphWindowMs}
      onLimitHistoryChange={setLimitGraphHistory}
      onRemove={(id) => setGraphs((current) => current.filter((graph) => graph.id !== id))}
      onRefresh={groups.some((group) => group.expanded) ? refreshGroupGraphs : undefined}
    />
  );
}
export default memo(LiveMonitoringGraphs);
