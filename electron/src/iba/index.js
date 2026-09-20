import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import IconButton from '@mui/material/IconButton';
import SvgIcon from '@mui/material/SvgIcon';
import Paper from '@mui/material/Paper';
import Typography from '@mui/material/Typography';
import Ipv4Input from './Ipv4Input';
import { createTheme, ThemeProvider } from '@mui/material/styles';
import CloseIcon from '@mui/icons-material/Close';
import RefreshIcon from '@mui/icons-material/Refresh';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import MonitoringTable from './MonitoringTable';
import { createPeekPayload } from './peekItem';
import SortableGroupItems, { moveGroupItem, withDefaultSubgroup } from './SortableGroupItems';
import MonitoringGraphsPanel from './MonitoringGraphsPanel';
import { GRAPH_REFRESH_MS } from './graphTiming';
import useIbaWebSocket from './useIbaWebSocket';
import { ReadingStoreContext } from './ReadingField';
import { calculateObservingHash } from './observing-hash.mjs';
import comparisonIdentical from './assets/comparison-identical.svg';
import comparisonDifferent from './assets/comparison-different.svg';
// TUKAJ
const ibaTheme = createTheme({
  palette: {
    mode: 'dark',
    background: { default: '#11161e', paper: '#1a222e' },
    primary: { main: '#8abaff' },
    secondary: { main: '#b8a0df' },
    text: { primary: '#e1e8f2', secondary: '#a4b2c5' },
    divider: '#344154'
  }
});

const HIDDEN_FIELDS = new Set(['id', 'identifier', 'name', 'ip_adress_of_cpu', 'ip_address_of_cpu', 'ipaddress', 'attachments']);
const SCHEMA_FIELDS = ['json', 'jsonStructure', 'json_structure', 'structure', 'dbStructure', 'db_structure', 'attachmentsSchema', 'attachmentSchema'];

const normalizeObservedValue = (value) => {
  if (!value || typeof value !== 'object') return null;
  // Compare DB definitions, excluding live readings and UI selection metadata.
  return [...['offset', 'name', 'structName', 'lid', 'rid', 'stdO', 'type'].map((field) => value[field] ?? ''), value.relationId ?? 0, (value.children ?? []).map(normalizeObservedValue)];
};

// Serialize once: recursively encoding child strings doubles escaping at each level.
const getObservedValueSignature = (value) => (value && typeof value === 'object' ? JSON.stringify(normalizeObservedValue(value)) : null);

const parseMonitoringData = (value) => {
  if (typeof value !== 'string') return value;
  try {
    return JSON.parse(value);
  } catch (parseError) {
    console.warn('DB monitoring structure is not valid JSON:', parseError);
    return value;
  }
};

const getMonitoringData = (monitoring) => {
  const schemaField = SCHEMA_FIELDS.find((field) => monitoring?.[field] !== undefined && monitoring?.[field] !== null);
  if (schemaField) return parseMonitoringData(monitoring[schemaField]);
  return Object.entries(monitoring || {}).reduce((data, [key, value]) => {
    if (!HIDDEN_FIELDS.has(key.toLowerCase())) data[key] = value;
    return data;
  }, {});
};

const getValueAtPath = (data, keyPath) => keyPath.reduce((current, key) => current?.[key], data);

const findMonitoringItemPath = (data, ip, target) => {
  if (!target || typeof target !== 'object') return null;
  const signature = getObservedValueSignature(target);
  let signaturePath = null;
  const visit = (value, keyPath) => {
    if (!value || typeof value !== 'object') return null;
    if (typeof value.type === 'string' && 'name' in value) {
      if (target.memAddress && value.memAddress === target.memAddress) return keyPath;
      if (!signaturePath && getObservedValueSignature(value) === signature) signaturePath = keyPath;
    }
    for (const [key, child] of Object.entries(value)) {
      if (key === 'observingList') continue;
      const found = visit(child, [...keyPath, Array.isArray(value) ? Number(key) : key]);
      if (found) return found;
    }
    return null;
  };
  return visit(data, [ip]) ?? signaturePath;
};

const getSessionObservedObjects = (ip, monitoring, data) => {
  const pathsBySignature = new Map();
  const visit = (value, keyPath) => {
    if (!value || typeof value !== 'object') return;
    if (typeof value.type === 'string' && 'name' in value) pathsBySignature.set(getObservedValueSignature(value), keyPath);
    Object.entries(value).forEach(([key, child]) => {
      if (key !== 'observingList') visit(child, [...keyPath, Array.isArray(value) ? Number(key) : key]);
    });
  };
  visit(data, [ip]);
  return monitoring.observingList.map((value, index) => {
    const keyPath = pathsBySignature.get(getObservedValueSignature(value)) ?? [ip, 'observingList', index];
    return { value, label: value.name, path: `data.${keyPath.join('.')}`, keyPath, pathKey: JSON.stringify(keyPath) };
  });
};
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
const createGraphPoint = (value, time) => (Number.isFinite(time) ? { time, value: toGraphValue(value) } : null);
const appendGraphPoint = (history, point) => {
  if (!point) return history;
  const existing = history.find((entry) => entry.time === point.time);
  if (existing && existing.value === point.value) return history;
  return [...history.filter((entry) => entry.time !== point.time), point].sort((a, b) => a.time - b.time);
};

const trimGraphHistory = (graphs, now, windowMs = DEFAULT_GRAPH_WINDOW_MS) => {
  const cutoff = now - windowMs;
  let changed = false;
  const trimmed = graphs.map((graph) => {
    const firstVisible = graph.history.findIndex((point) => point.time >= cutoff);
    // Keep one point before the viewport for continuous lines at the left edge.
    const keepFrom = firstVisible < 0 ? Math.max(0, graph.history.length - 1) : Math.max(0, firstVisible - 1);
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

function IBA(props) {
  const { sendMessage, sendPacket, sessions, groups, setGroups, observingResponses, connected, ws, clientUUID, readingStore } = useIbaWebSocket();
  const [monitoringObjects, setMonitoringObjects] = useState({});
  const [selectedSession, setSelectedSession] = useState(null);
  const [focusedMonitoringItem, setFocusedMonitoringItem] = useState(null);
  const [pendingObjects, setPendingObjects] = useState([]);
  const appliedObservingResponses = useRef({});
  const currentIbaState = ws['current-iba-state'];
  const matchingSessionIps = useMemo(
    () =>
      new Set(
        Object.entries(currentIbaState?.sessions ?? {})
          .filter(([ip, session]) => monitoringObjects[ip]?.schemaHash != null && monitoringObjects[ip].schemaHash === session?.sessionHash)
          .map(([ip]) => ip)
      ),
    [currentIbaState, monitoringObjects]
  );
  const [graphs, setGraphs] = useState([]);
  const graphAddressesRef = useRef(new Set());
  graphAddressesRef.current = new Set(graphs.map((graph) => readingStore.key(graph.keyPath[0], graph.memAddress)));
  useEffect(() => {
    const pending = new Map();
    const unsubscribe = readingStore.subscribeBatch((changed) => {
      changed.forEach((key) => {
        if (!graphAddressesRef.current.has(key)) return;
        const [ip, address] = JSON.parse(key);
        const reading = readingStore.get(ip, address);
        if (!reading) return;
        if (!pending.has(key)) pending.set(key, []);
        pending.get(key).push(reading);
      });
    });
    const timer = setInterval(() => {
      if (!pending.size) return;
      const batch = new Map(pending);
      pending.clear();
      setGraphs((current) => {
        let updated = false;
        const next = current.map((graph) => {
          const samples = batch.get(readingStore.key(graph.keyPath[0], graph.memAddress));
          if (!samples?.length) return graph;
          updated = true;
          let history = graph.history;
          let yDomain = graph.yDomain;
          samples.forEach((reading) => {
            const value = toGraphValue(reading.actualValue);
            history = appendGraphPoint(history, createGraphPoint(value, reading.lastUpdateTime));
            yDomain = expandGraphDomain(yDomain, value);
          });
          const latestValue = toGraphValue(samples[samples.length - 1].actualValue);
          return { ...graph, sourceValue: latestValue, latestValue, graphable: latestValue !== null, yDomain, history };
        });
        return updated ? next : current;
      });
    }, GRAPH_REFRESH_MS);
    return () => {
      unsubscribe();
      clearInterval(timer);
      pending.clear();
    };
  }, [readingStore]);
  const [limitGraphHistory, setLimitGraphHistory] = useState(true);
  const [graphWindowMs, setGraphWindowMs] = useState(DEFAULT_GRAPH_WINDOW_MS);
  const [error, setError] = useState('');
  const [horizontalRatio, setHorizontalRatio] = useState(null);
  const horizontalDragRef = useRef(null);
  const [monitoringRatio, setMonitoringRatio] = useState(0.5);
  const splitRef = useRef(null);
  const splitDragRef = useRef(null);
  const viewRef = useRef(null);
  useEffect(() => {
    if (limitGraphHistory) setGraphs((current) => trimGraphHistory(current, Date.now(), graphWindowMs));
  }, [graphs, limitGraphHistory, graphWindowMs]);

  useEffect(() => {
    if (!limitGraphHistory) return undefined;
    // Storage cleanup runs independently of the graph's drawing clock.
    const timer = setInterval(() => setGraphs((current) => trimGraphHistory(current, Date.now(), graphWindowMs)), 250);
    return () => clearInterval(timer);
  }, [limitGraphHistory, graphWindowMs]);
  useLayoutEffect(() => {
    const view = viewRef.current;
    const fitViewport = () => {
      const top = view.getBoundingClientRect().top + window.scrollY;
      view.style.height = `${Math.max(0, window.innerHeight - top)}px`;
    };
    fitViewport();
    window.addEventListener('resize', fitViewport);
    const observer = new ResizeObserver(fitViewport);
    const header = document.querySelector('.c-header');
    if (header) observer.observe(header);
    return () => {
      window.removeEventListener('resize', fitViewport);
      observer.disconnect();
    };
  }, []);
  const [plcIp, setPlcIp] = useState('');
  const [databaseFilter, setDatabaseFilter] = useState('');
  const revealMonitoringItem = (item) => {
    const ip = item.keyPath[0];
    const keyPath = findMonitoringItemPath(allMonitoringData[ip], ip, item.value);
    setSelectedSession(ip);
    setDatabaseFilter('');
    setFocusedMonitoringItem(keyPath ? { keyPath } : null);
  };
  const isValidPlcIp = /^(\d{1,3}\.){3}\d{1,3}$/.test(plcIp) && plcIp.split('.').every((part) => Number(part) <= 255);
  const groupCounter = useRef(0);

  const allMonitoringData = useMemo(() => {
    // Keep session keys stable when CPUs are added or removed.
    return Object.fromEntries(Object.entries(monitoringObjects || {}).map(([sessionKey, monitoring]) => [sessionKey, getMonitoringData(monitoring)]));
  }, [monitoringObjects]);

  const sessionKeys = Object.keys(monitoringObjects);
  const hasSelectedSession = selectedSession !== null && Object.prototype.hasOwnProperty.call(monitoringObjects, selectedSession);
  const monitoringData = useMemo(() => (hasSelectedSession ? { [selectedSession]: allMonitoringData[selectedSession] } : {}), [allMonitoringData, hasSelectedSession, selectedSession]);

  useEffect(() => {
    if (!hasSelectedSession) setSelectedSession(null);
  }, [hasSelectedSession]);

  const selectedPathSet = useMemo(() => new Set([...pendingObjects, ...groups.flatMap((group) => group.objects)].map((item) => item.pathKey)), [pendingObjects, groups]);
  const groupedAncestorPathSet = useMemo(() => {
    const paths = new Set();
    groups.forEach((group) =>
      group.objects.forEach((item) => {
        for (let length = 1; length <= item.keyPath.length; length += 1) paths.add(JSON.stringify(item.keyPath.slice(0, length)));
      })
    );
    return paths;
  }, [groups]);
  const observingHashInput = JSON.stringify(groups.map((group) => ({ id: group.id, ip: group.ip, values: group.objects.map((item) => item.value) })));
  const [groupHashResults, setGroupHashResults] = useState({ input: null, hashes: {} });
  useEffect(() => {
    let cancelled = false;
    Promise.all(
      JSON.parse(observingHashInput).map(async (group) => {
        try {
          return [group.id, await calculateObservingHash(group.values)];
        } catch (error) {
          console.warn('Unable to calculate observing hash', group.ip, error);
          return [group.id, null];
        }
      })
    ).then((entries) => {
      if (!cancelled) setGroupHashResults({ input: observingHashInput, hashes: Object.fromEntries(entries) });
    });
    return () => {
      cancelled = true;
    };
  }, [observingHashInput]);
  const observedGroupIds = new Set(
    groups
      .filter((group) => groupHashResults.input === observingHashInput && groupHashResults.hashes[group.id] != null && groupHashResults.hashes[group.id] === currentIbaState?.observing?.[group.ip])
      .map((group) => group.id)
  );

  useEffect(() => {
    setMonitoringObjects(sessions && typeof sessions === 'object' && !Array.isArray(sessions) ? sessions : {});
  }, [sessions]);

  useEffect(() => {
    setPendingObjects((current) => current.map((item) => ({ ...item, value: getValueAtPath(allMonitoringData, item.keyPath) })));
    const replacements = new Map();
    Object.entries(observingResponses).forEach(([ip, observingList]) => {
      if (appliedObservingResponses.current[ip] !== observingList) {
        replacements.set(ip, getSessionObservedObjects(ip, { observingList }, allMonitoringData[ip]));
      }
    });
    appliedObservingResponses.current = observingResponses;
    setGroups((current) => {
      const updated = current.map((group) =>
        withDefaultSubgroup({
          ...group,
          objects: replacements.has(group.ip)
            ? replacements.get(group.ip).map((item) => ({
                ...item,
                subgroupId: group.objects.some((previous) => previous.pathKey === item.pathKey) ? group.objects.find((previous) => previous.pathKey === item.pathKey).subgroupId : 'subgroup-1'
              }))
            : group.objects.map((item) => ({ ...item, value: getValueAtPath(allMonitoringData, item.keyPath) ?? item.value }))
        })
      );
      Object.entries(monitoringObjects).forEach(([ip, monitoring]) => {
        if (updated.some((group) => group.ip === ip) || !Array.isArray(monitoring?.observingList) || !monitoring.observingList.length) return;
        updated.push(
          withDefaultSubgroup({
            id: `session_group_${ip}`,
            ip,
            title: `Group ${ip}`,
            expanded: true,
            objects: getSessionObservedObjects(ip, monitoring, allMonitoringData[ip])
          })
        );
      });
      return updated;
    });
  }, [allMonitoringData, monitoringObjects, observingResponses]);

  useEffect(() => {
    setGraphs((current) =>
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
        )
    );
  }, [groups, readingStore]);

  const addMonitoringItem = (item, groupId = null, destination = 'main', index = 0) => {
    const ip = item.keyPath[0];
    let group = groups.find((entry) => (groupId === null ? entry.ip === ip : entry.id === groupId && entry.ip === ip));
    const createGroup = !group && groupId === null;
    if (createGroup) {
      groupCounter.current += 1;
      group = { id: `group_${Date.now()}_${groupCounter.current}`, ip, title: `Group ${ip}`, expanded: true, objects: [] };
    }
    if (!group) return;
    const pathKey = JSON.stringify(item.keyPath);
    const existing = group.objects.find((entry) => entry.pathKey === pathKey || (item.value.memAddress && entry.value?.memAddress === item.value.memAddress));
    const base = withDefaultSubgroup({ ...group, expanded: true, objects: existing ? group.objects : [...group.objects, { ...item, pathKey, subgroupId: null }] });
    const updatedGroup = moveGroupItem(base, existing?.pathKey ?? pathKey, destination, index);
    setGroups((current) => (createGroup ? [...current, updatedGroup] : current.map((entry) => (entry.id === group.id ? updatedGroup : entry))));
    sendMessage({ ip, group: updatedGroup }, 'iba-observe-upload');
    setPendingObjects((current) => current.filter((entry) => entry.pathKey !== pathKey));
  };

  const togglePendingObject = (item) => {
    const pathKey = JSON.stringify(item.keyPath);
    if (selectedPathSet.has(pathKey)) {
      setPendingObjects((current) => current.filter((selected) => selected.pathKey !== pathKey));
      const updated = groups.map((group) => {
        if (!group.objects.some((entry) => entry.pathKey === pathKey)) return group;
        const next = { ...group, objects: group.objects.filter((entry) => entry.pathKey !== pathKey) };
        sendMessage({ ip: group.ip, group: next }, 'iba-observe-upload');
        return next;
      });
      setGroups(updated);
      setGraphs((current) => current.filter((graph) => graph.objectPathKey !== pathKey));
    } else addMonitoringItem(item);
  };

  const dropMonitoringItem = (event, groupId, ip, destination = 'main', index = 0) => {
    const type = 'application/x-iba-monitoring-' + ip;
    if (!Array.from(event.dataTransfer.types).includes(type)) return;
    event.preventDefault();
    event.stopPropagation();
    let keyPath;
    try {
      keyPath = JSON.parse(event.dataTransfer.getData(type));
    } catch {
      return;
    }
    if (!Array.isArray(keyPath) || keyPath[0] !== ip) return;
    const value = getValueAtPath(allMonitoringData, keyPath);
    if (!value || typeof value.type !== 'string' || ['STRUCT', 'ARRAY', 'UNKNOWN'].includes(value.type.trim().toUpperCase()) || value.readable === false) return;
    const pathKey = JSON.stringify(keyPath);
    const item = { value, label: value.name, path: 'data.' + keyPath.join('.'), keyPath, pathKey };
    addMonitoringItem(item, groupId, destination, index);
  };

  const removeGroup = useCallback((groupId) => {
    setGroups((current) => current.filter((group) => group.id !== groupId));
    setGraphs((current) => current.filter((graph) => graph.groupId !== groupId));
  }, []);

  const refreshGroupGraphs = useCallback(() => {
    setGraphs((current) =>
      groups
        .filter((group) => group.expanded)
        .flatMap((group) =>
          group.objects
            .filter((item) => item.subgroupId)
            .map((item) => current.find((graph) => graph.groupId === group.id && graph.objectPathKey === item.pathKey) || createObjectGraph(group.id, item, readingStore))
        )
    );
  }, [groups, readingStore]);

  const peekMonitoringItem = useCallback((item) => sendMessage(createPeekPayload(item), 'peek-item'), [sendMessage]);
  const writeMonitoringValue = useCallback((item, value) => sendMessage({ ip: item.keyPath[0], DBValue: item.value, value }, 'iba-update-value'), [sendMessage]);

  const reorderObjectsInGroup = useCallback((groupId, pathKey, destinationId, destinationIndex) => {
    setGroups((current) => current.map((group) => (group.id === groupId ? moveGroupItem(group, pathKey, destinationId, destinationIndex) : group)));
  }, []);

  const removeObjectFromGroup = useCallback(
    (groupId, objectPathKey) => {
      const group = groups.find((entry) => entry.id === groupId);
      if (!group || !group.objects.some((item) => item.pathKey === objectPathKey)) return;
      const updatedGroup = { ...group, objects: group.objects.filter((item) => item.pathKey !== objectPathKey) };
      setGroups((current) => current.map((entry) => (entry.id === groupId ? updatedGroup : entry)));
      setGraphs((current) => current.filter((graph) => graph.groupId !== groupId || graph.objectPathKey !== objectPathKey));
      sendMessage({ ip: group.ip, group: updatedGroup }, 'iba-observe-upload');
    },
    [groups, sendMessage, setGroups]
  );

  const renderSplitHandle = (label) => (
    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
      <Box
        component="button"
        type="button"
        role="separator"
        aria-label={label}
        aria-orientation="horizontal"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={Math.round(monitoringRatio * 100)}
        title="Drag to resize panels. Double-click to reset to equal sizes."
        onPointerDown={(event) => {
          if (event.button !== 0) return;
          event.preventDefault();
          event.currentTarget.focus();
          event.currentTarget.setPointerCapture(event.pointerId);
          splitDragRef.current = { y: event.clientY, ratio: monitoringRatio, height: splitRef.current.getBoundingClientRect().height - 16 };
        }}
        onPointerMove={(event) => {
          const drag = splitDragRef.current;
          if (!drag || !event.currentTarget.hasPointerCapture(event.pointerId) || drag.height <= 0) return;
          const minRatio = Math.min(0.5, 5 / drag.height);
          setMonitoringRatio(Math.max(minRatio, Math.min(1 - minRatio, drag.ratio + (event.clientY - drag.y) / drag.height)));
        }}
        onPointerUp={(event) => {
          splitDragRef.current = null;
          if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
        }}
        onLostPointerCapture={() => {
          splitDragRef.current = null;
        }}
        onPointerCancel={() => {
          splitDragRef.current = null;
        }}
        onDoubleClick={() => setMonitoringRatio(0.5)}
        onKeyDown={(event) => {
          if (!['ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) return;
          event.preventDefault();
          const height = Math.max(10, (splitRef.current?.getBoundingClientRect().height ?? 26) - 16);
          const minRatio = Math.min(0.5, 5 / height);
          setMonitoringRatio((ratio) =>
            event.key === 'Home' ? minRatio : event.key === 'End' ? 1 - minRatio : Math.max(minRatio, Math.min(1 - minRatio, ratio + (event.key === 'ArrowDown' ? 0.05 : -0.05)))
          );
        }}
        sx={{
          width: 52,
          height: 8,
          p: 0,
          border: '1px solid #617189',
          borderRadius: '6px',
          bgcolor: '#202c3b',
          cursor: 'ns-resize',
          touchAction: 'none',
          userSelect: 'none',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          '&:hover': { bgcolor: '#344154' },
          '&:focus-visible': { outline: '2px solid #8abaff', outlineOffset: 1 }
        }}>
        <Box component="span" sx={{ width: 22, height: 4, borderTop: '1px solid #a4b2c5', borderBottom: '1px solid #a4b2c5' }} />
      </Box>
    </Box>
  );

  return (
    <ThemeProvider theme={ibaTheme}>
      <ReadingStoreContext.Provider value={readingStore}>
        <Box
          ref={viewRef}
          sx={{
            display: 'grid',
            gridTemplateColumns: horizontalRatio === null ? 'minmax(5px, 1fr) 16px minmax(5px, min(380px, 35%))' : `minmax(5px, ${horizontalRatio}fr) 16px minmax(5px, ${1 - horizontalRatio}fr)`,
            gap: 0,
            p: 2,
            height: '100vh',
            boxSizing: 'border-box',
            minHeight: 0,
            overflow: 'auto',
            bgcolor: 'background.default',
            color: 'text.primary',
            colorScheme: 'dark',
            '& *': { scrollbarColor: '#46566d #171e29', scrollbarWidth: 'thin' }
          }}>
          <Box ref={splitRef} sx={{ flex: 1, minWidth: 0, minHeight: 0, display: 'grid', gridTemplateRows: `minmax(0, ${monitoringRatio}fr) 16px minmax(0, ${1 - monitoringRatio}fr)` }}>
            <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
              <Box sx={{ px: 2, py: 1.25, display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 2, borderBottom: '1px solid #344154', flexShrink: 0 }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
                  <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                    PLC analyzer
                  </Typography>
                  <Box role="status" sx={{ display: 'flex', alignItems: 'center', gap: 0.75, fontSize: 12, color: 'text.secondary', whiteSpace: 'nowrap' }}>
                    <Box component="span" aria-hidden="true" sx={{ width: 9, height: 9, borderRadius: '50%', bgcolor: connected ? '#63df87' : '#f06b75', flexShrink: 0 }} />
                    {connected ? 'Connected' : 'Disconnected'}
                  </Box>
                </Box>
                <Box sx={{ display: 'flex', gap: 1, flexShrink: 0 }}>
                  <Box
                    component="label"
                    sx={{
                      position: 'relative',
                      display: 'flex',
                      alignItems: 'center',
                      width: 180,
                      height: 40,
                      px: 0.5,
                      border: '1px solid #617189',
                      borderRadius: 1,
                      m: 0,
                      '&:focus-within': { borderColor: 'primary.main', boxShadow: '0 0 0 1px #8abaff' }
                    }}>
                    <Typography component="span" sx={{ position: 'absolute', top: -9, left: 8, px: 0.5, bgcolor: 'background.paper', color: 'text.secondary', fontSize: 11 }}>
                      DB number or name
                    </Typography>
                    <Box
                      component="input"
                      value={databaseFilter}
                      onChange={(event) => setDatabaseFilter(event.target.value)}
                      autoComplete="off"
                      spellCheck={false}
                      sx={{ width: '100%', minWidth: 0, p: '6px 4px', border: 0, outline: 0, background: 'transparent', color: 'text.primary', font: '13px monospace' }}
                    />
                  </Box>
                  <Ipv4Input value={plcIp} onChange={setPlcIp} />
                  <Button variant="contained" disabled={!isValidPlcIp} onClick={() => sendMessage({ ip: plcIp }, 'iba-address-book')}>
                    Read PLC
                  </Button>
                </Box>
              </Box>
              <Box sx={{ flex: 1, minHeight: 0 }}>
                {Object.keys(monitoringData).length ? (
                  <MonitoringTable
                    key={selectedSession}
                    data={monitoringData}
                    databaseFilter={databaseFilter}
                    onSelectObject={togglePendingObject}
                    selectedObjectPathSet={selectedPathSet}
                    groupedAncestorPathSet={groupedAncestorPathSet}
                    focusRequest={focusedMonitoringItem}
                    showWriteInputs
                    onWriteValue={writeMonitoringValue}
                    onPeekItem={peekMonitoringItem}
                  />
                ) : (
                  <Box sx={{ height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center', color: 'text.secondary' }}>
                    {error || (sessionKeys.length ? 'Select an open session to view its monitoring data.' : 'No open sessions.')}
                  </Box>
                )}
              </Box>
            </Paper>
            {renderSplitHandle('Resize monitoring data and graph panels')}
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
          </Box>

          <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', minWidth: 0 }}>
            <Box
              component="button"
              type="button"
              role="separator"
              aria-orientation="vertical"
              aria-label="Resize monitoring and sessions panels"
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={Math.round((horizontalRatio ?? 0.65) * 100)}
              title="Drag to resize panels. Double-click to reset."
              onPointerDown={(event) => {
                if (event.button !== 0) return;
                event.preventDefault();
                event.currentTarget.focus();
                event.currentTarget.setPointerCapture(event.pointerId);
                horizontalDragRef.current = { x: event.clientX, left: splitRef.current.getBoundingClientRect().width, width: viewRef.current.clientWidth - 48 };
              }}
              onPointerMove={(event) => {
                const drag = horizontalDragRef.current;
                if (!drag || drag.width < 10 || !event.currentTarget.hasPointerCapture(event.pointerId)) return;
                setHorizontalRatio(Math.max(5, Math.min(drag.width - 5, drag.left + event.clientX - drag.x)) / drag.width);
              }}
              onPointerUp={(event) => {
                horizontalDragRef.current = null;
                if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
              }}
              onPointerCancel={() => {
                horizontalDragRef.current = null;
              }}
              onLostPointerCapture={() => {
                horizontalDragRef.current = null;
              }}
              onDoubleClick={() => setHorizontalRatio(null)}
              onKeyDown={(event) => {
                if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
                event.preventDefault();
                const width = Math.max(10, viewRef.current.clientWidth - 48);
                const minimum = 5 / width;
                const ratio = splitRef.current.getBoundingClientRect().width / width;
                setHorizontalRatio(event.key === 'Home' ? minimum : event.key === 'End' ? 1 - minimum : Math.max(minimum, Math.min(1 - minimum, ratio + (event.key === 'ArrowRight' ? 0.05 : -0.05))));
              }}
              sx={{
                width: 8,
                height: 52,
                p: 0,
                border: '1px solid #617189',
                borderRadius: '6px',
                bgcolor: '#202c3b',
                cursor: 'ew-resize',
                touchAction: 'none',
                userSelect: 'none',
                '&:hover': { bgcolor: '#344154' },
                '&:focus-visible': { outline: '2px solid #8abaff', outlineOffset: 1 }
              }}
            />
          </Box>
          <Box sx={{ minWidth: 0, minHeight: 0, overflow: 'hidden', display: 'flex' }}>
            <Box
              id="iba-sessions-sidebar"
              sx={{
                width: '100%',
                minWidth: 0,
                minHeight: 0,
                display: 'grid',
                whiteSpace: 'nowrap',
                '& .MuiTypography-root': { whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis', minWidth: 0 },
                gridTemplateRows: `minmax(0, ${monitoringRatio}fr) 16px minmax(0, ${1 - monitoringRatio}fr)`
              }}>
              <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
                <Typography variant="subtitle1" sx={{ px: 2, py: 1.5, fontWeight: 600, borderBottom: '1px solid #344154', flexShrink: 0 }}>
                  Open sessions
                </Typography>
                <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto', py: 0.5 }}>
                  {sessionKeys.map((sessionKey) => (
                    <Box
                      key={sessionKey}
                      sx={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: 1,
                        width: '100%',
                        px: 1.5,
                        py: 0.5,
                        border: 0,
                        textAlign: 'left',
                        color: 'text.primary',
                        bgcolor: selectedSession === sessionKey ? '#304b6b' : 'transparent',
                        cursor: 'pointer',
                        font: '12px Tahoma, Arial, sans-serif',
                        '&:hover': { bgcolor: '#26364a' },
                        '&:focus-visible': { outline: '1px solid #8abaff', outlineOffset: -1 }
                      }}>
                      <Box
                        component="button"
                        type="button"
                        onClick={() => setSelectedSession(sessionKey)}
                        aria-pressed={selectedSession === sessionKey}
                        sx={{
                          display: 'flex',
                          alignItems: 'center',
                          gap: 1,
                          flex: 1,
                          minWidth: 0,
                          p: 0,
                          border: 0,
                          bgcolor: 'transparent',
                          color: 'inherit',
                          font: 'inherit',
                          textAlign: 'left',
                          cursor: 'pointer',
                          '&:focus-visible': { outline: '1px solid #8abaff' }
                        }}>
                        <Box
                          component="img"
                          src={matchingSessionIps.has(sessionKey) ? comparisonIdentical : comparisonDifferent}
                          alt={matchingSessionIps.has(sessionKey) ? 'Session hash matches server' : 'Session hash differs or is unavailable'}
                          title={matchingSessionIps.has(sessionKey) ? 'Session hash matches server' : 'Session hash differs or is unavailable'}
                          sx={{ width: 18, height: 18, flexShrink: 0 }}
                        />
                        <span className="iba-db-icon is-database" aria-hidden="true" />
                        <Box component="span" title={sessionKey} sx={{ fontWeight: 700, whiteSpace: 'nowrap', minWidth: 0, flexShrink: 1, overflow: 'hidden', textOverflow: 'ellipsis' }}>
                          {sessionKey}
                        </Box>
                        <Box
                          component="span"
                          title={String(monitoringObjects[sessionKey]?.connectionState ?? 'Unknown')}
                          sx={{ color: 'text.secondary', fontSize: '10px', minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                          {String(monitoringObjects[sessionKey]?.connectionState ?? 'Unknown')}
                        </Box>
                        <Box
                          component="span"
                          role="img"
                          aria-label={connected && monitoringObjects[sessionKey]?.connected === true ? 'Connected' : 'Disconnected'}
                          title={connected && monitoringObjects[sessionKey]?.connected === true ? 'Connected' : 'Disconnected'}
                          sx={{
                            ml: 'auto',
                            width: 9,
                            height: 9,
                            flexShrink: 0,
                            borderRadius: '50%',
                            bgcolor: connected && monitoringObjects[sessionKey]?.connected === true ? '#63df87' : '#f06b75',
                            boxShadow: connected && monitoringObjects[sessionKey]?.connected === true ? '0 0 5px #63df8766' : '0 0 5px #f06b7566'
                          }}
                        />
                      </Box>
                      <IconButton
                        size="small"
                        sx={{ width: 28, height: 28, flexShrink: 0 }}
                        disabled={!connected}
                        onClick={() => sendPacket({ identifier: 'request-data', clientUUID, type: 'session', ip: sessionKey })}
                        aria-label={`Upload session ${sessionKey} from device`}
                        title="Upload session from device">
                        <SvgIcon sx={{ fontSize: 18 }} viewBox="0 0 16 16">
                          <path d="M2 11.5v3h12v-3" fill="none" stroke="#a4b2c5" strokeWidth="1.5" />
                          <path d="M6 12h4V6h3L8 1 3 6h3Z" fill="#f5a33b" stroke="#925e20" strokeWidth="0.7" />
                        </SvgIcon>
                      </IconButton>
                      <IconButton
                        size="small"
                        aria-label={`Refresh session ${sessionKey}`}
                        title={`Refresh session ${sessionKey}`}
                        onClick={() => sendMessage({ ip: sessionKey }, 'iba-refresh-session')}
                        sx={{ p: 0, flexShrink: 0, bgcolor: 'transparent' }}>
                        <RefreshIcon sx={{ fontSize: 20 }} />
                      </IconButton>
                    </Box>
                  ))}
                  {!sessionKeys.length && (
                    <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>
                      No open sessions.
                    </Typography>
                  )}
                </Box>
              </Paper>
              <Box aria-hidden="true" />
              <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
                <Typography variant="subtitle1" sx={{ px: 2, py: 1.5, fontWeight: 600, borderBottom: '1px solid #344154' }}>
                  Selected groups
                </Typography>
                <Box
                  onDragOver={(event) => {
                    if (groups.length || !Array.from(event.dataTransfer.types).some((type) => type.startsWith('application/x-iba-monitoring-'))) return;
                    event.preventDefault();
                    event.dataTransfer.dropEffect = 'copy';
                  }}
                  onDrop={(event) => {
                    if (groups.length) return;
                    const type = Array.from(event.dataTransfer.types).find((entry) => entry.startsWith('application/x-iba-monitoring-'));
                    if (type) dropMonitoringItem(event, null, type.slice('application/x-iba-monitoring-'.length));
                  }}
                  sx={{ flex: 1, minHeight: 0, overflow: 'auto' }}>
                  {groups.length ? (
                    groups.map((group) => (
                      <Box
                        key={group.id}
                        onDragOver={(event) => {
                          if (!Array.from(event.dataTransfer.types).includes('application/x-iba-monitoring-' + group.ip)) return;
                          event.preventDefault();
                          event.dataTransfer.dropEffect = 'copy';
                        }}
                        onDrop={(event) => dropMonitoringItem(event, group.id, group.ip)}
                        sx={{ borderBottom: '1px solid #344154' }}>
                        <Box sx={{ px: 1, py: 0.5, display: 'flex', alignItems: 'center', bgcolor: '#242f3e' }}>
                          <ExpandMoreIcon fontSize="small" />
                          <Box
                            component="img"
                            src={observedGroupIds.has(group.id) ? comparisonIdentical : comparisonDifferent}
                            alt={observedGroupIds.has(group.id) ? 'Selection hash matches server observing hash' : 'Selection hash differs from server or is unavailable'}
                            title={observedGroupIds.has(group.id) ? 'Selection hash matches server observing hash' : 'Selection hash differs from server or is unavailable'}
                            sx={{ width: 18, height: 18, mr: 0.75, flexShrink: 0 }}
                          />
                          <Typography variant="body2" sx={{ flex: 1, minWidth: 0, fontWeight: 700 }}>
                            Group {group.ip} ({group.objects.length})
                          </Typography>
                          <IconButton
                            size="small"
                            sx={{ width: 28, height: 28, flexShrink: 0 }}
                            onClick={() => sendMessage({ ip: group.ip, group }, 'iba-observe-upload')}
                            aria-label={`Download ${group.title} to device`}
                            title="Download to device">
                            <SvgIcon sx={{ fontSize: 18 }} viewBox="0 0 16 16">
                              <path d="M2 11.5v3h12v-3" fill="none" stroke="#a4b2c5" strokeWidth="1.5" />
                              <path d="M6 1h4v6h3l-5 5-5-5h3Z" fill="#438dcc" stroke="#244f75" strokeWidth="0.7" />
                            </SvgIcon>
                          </IconButton>
                          <IconButton
                            size="small"
                            sx={{ width: 28, height: 28, flexShrink: 0 }}
                            disabled={!connected}
                            onClick={() => sendPacket({ identifier: 'request-data', clientUUID, type: 'observing', ip: group.ip })}
                            aria-label={`Upload ${group.title} from device`}
                            title="Upload from device">
                            <SvgIcon sx={{ fontSize: 18 }} viewBox="0 0 16 16">
                              <path d="M2 11.5v3h12v-3" fill="none" stroke="#a4b2c5" strokeWidth="1.5" />
                              <path d="M6 12h4V6h3L8 1 3 6h3Z" fill="#f5a33b" stroke="#925e20" strokeWidth="0.7" />
                            </SvgIcon>
                          </IconButton>
                          <IconButton
                            size="small"
                            sx={{ width: 28, height: 28, flexShrink: 0 }}
                            onClick={(event) => {
                              event.stopPropagation();
                              removeGroup(group.id);
                            }}
                            aria-label={`Remove ${group.title}`}>
                            <CloseIcon sx={{ fontSize: 18 }} />
                          </IconButton>
                        </Box>
                        {group.expanded && (
                          <SortableGroupItems group={group} onMove={reorderObjectsInGroup} onMonitoringDrop={dropMonitoringItem}>
                            {(selectedObject) => (
                              <Box key={selectedObject.pathKey} sx={{ display: 'flex', alignItems: 'flex-start' }}>
                                <Box
                                  role="button"
                                  tabIndex={0}
                                  aria-label={`Show ${selectedObject.label || selectedObject.path} in monitoring data`}
                                  onClick={() => revealMonitoringItem(selectedObject)}
                                  onKeyDown={(event) => {
                                    if (event.target !== event.currentTarget || !['Enter', ' '].includes(event.key)) return;
                                    event.preventDefault();
                                    revealMonitoringItem(selectedObject);
                                  }}
                                  sx={{ flex: 1, minWidth: 0, cursor: 'pointer', '&:focus-visible': { outline: '1px solid #8abaff' } }}>
                                  <MonitoringTable
                                    data={selectedObject.value}
                                    label={selectedObject.label || 'object'}
                                    path={selectedObject.path}
                                    keyPath={selectedObject.keyPath}
                                    fillHeight={false}
                                    constrainWidth
                                  />
                                </Box>
                                <IconButton
                                  size="small"
                                  sx={{ p: '2px', mt: '2px' }}
                                  onClick={() => removeObjectFromGroup(group.id, selectedObject.pathKey)}
                                  aria-label={`Remove ${selectedObject.path} from ${group.title}`}>
                                  <CloseIcon fontSize="inherit" />
                                </IconButton>
                              </Box>
                            )}
                          </SortableGroupItems>
                        )}
                      </Box>
                    ))
                  ) : (
                    <Box sx={{ height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center', px: 2, textAlign: 'center' }}>
                      <Typography variant="body2" color="text.secondary">
                        Drag a monitoring item here to create a group.
                      </Typography>
                    </Box>
                  )}
                </Box>
              </Paper>
            </Box>
          </Box>
        </Box>
      </ReadingStoreContext.Provider>
    </ThemeProvider>
  );
}

export default memo(IBA);
