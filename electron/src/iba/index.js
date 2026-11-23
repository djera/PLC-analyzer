import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Switch from '@mui/material/Switch';
import FormControlLabel from '@mui/material/FormControlLabel';
import CircularProgress from '@mui/material/CircularProgress';
import IconButton from '@mui/material/IconButton';
import SvgIcon from '@mui/material/SvgIcon';
import Paper from '@mui/material/Paper';
import Typography from '@mui/material/Typography';
import Ipv4Input from './Ipv4Input';
import { createTheme, ThemeProvider } from '@mui/material/styles';
import CloseIcon from '@mui/icons-material/Close';
import RefreshIcon from '@mui/icons-material/Refresh';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import MonitoringTable from './MonitoringTable';
import { createPeekPayload } from './peekItem';
import SortableGroupItems, { moveGroupItem, withDefaultSubgroup } from './SortableGroupItems';
import LiveMonitoringGraphs from './LiveMonitoringGraphs';
import ProgramBlocks from './ProgramBlocks';
import NetworkView from './NetworkView';
import FuSnapshot from './FuSnapshot';
import FuSavedSnapshots from './FuSavedSnapshots';
import RecordedSessions from './RecordedSessions';
import RecordedSignals from './RecordedSignals';
import RecordedMonitoringGraphs from './RecordedMonitoringGraphs';
import useRecordedSignals from './useRecordedSignals';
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
  if (!target?.memAddress) return null;
  const visit = (value, keyPath) => {
    if (!value || typeof value !== 'object') return null;
    if (typeof value.type === 'string' && 'name' in value) {
      if (value.memAddress === target.memAddress) return keyPath;
    }
    for (const [key, child] of Object.entries(value)) {
      if (key === 'observingList') continue;
      const found = visit(child, [...keyPath, Array.isArray(value) ? Number(key) : key]);
      if (found) return found;
    }
    return null;
  };
  return visit(data, [ip]);
};

const getSessionObservedObjects = (ip, monitoring, data) => {
  const pathsByAddress = new Map();
  const visit = (value, keyPath) => {
    if (!value || typeof value !== 'object') return;
    if (typeof value.type === 'string' && 'name' in value && value.memAddress && !pathsByAddress.has(value.memAddress)) {
      pathsByAddress.set(value.memAddress, keyPath);
    }
    Object.entries(value).forEach(([key, child]) => {
      if (key !== 'observingList') visit(child, [...keyPath, Array.isArray(value) ? Number(key) : key]);
    });
  };
  visit(data, [ip]);
  return monitoring.observingList.map((value, index) => {
    const keyPath = pathsByAddress.get(value.memAddress) ?? [ip, 'observingList', index];
    return { value, label: value.name, path: `data.${keyPath.join('.')}`, keyPath, pathKey: JSON.stringify(keyPath) };
  });
};
function IBA(props) {
  const { embedded: embeddedInInfotainment = false } = props;
  const { sendMessage, sendPacket, sessions, groups, setGroups, observingResponses, programResponses, fuSnapshot, fuHistory, fuCatalogs, connected, incomingKBps, ws, clientUUID, readingStore, cacheLoading, cacheProgress, wsEndpoint } =
    useIbaWebSocket();
  const [monitoringObjects, setMonitoringObjects] = useState({});
  const [selectedSession, setSelectedSession] = useState(null);
  const [selectedRecordingSession, setSelectedRecordingSession] = useState(null);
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
  const [error, setError] = useState('');
  const [horizontalRatio, setHorizontalRatio] = useState(null);
  const horizontalDragRef = useRef(null);
  const [activeView, setActiveView] = useState('address-book');
  const recordedSignals = useRecordedSignals(activeView === 'records' ? selectedRecordingSession?.recordingId : null, wsEndpoint);
  const splitRef = useRef(null);
  const viewRef = useRef(null);
  useLayoutEffect(() => {
    if (embeddedInInfotainment) return undefined;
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
  }, [embeddedInInfotainment]);
  const [plcIp, setPlcIp] = useState('');
  const [databaseFilter, setDatabaseFilter] = useState('');
  const [showSystemStructs, setShowSystemStructs] = useState(false);
  const [readDeviceData, setReadDeviceData] = useState(false);
  const revealMonitoringItem = (item) => {
    setActiveView('address-book');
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
  const observingHashInput = useMemo(() => JSON.stringify(groups.map((group) => ({ id: group.id, ip: group.ip, values: group.objects.map((item) => item.value) }))), [groups]);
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
      const updated = current.map((group) => {
        if (replacements.has(group.ip))
          return withDefaultSubgroup({
            ...group,
            objects: replacements.get(group.ip).map((item) => ({
              ...item,
              subgroupId: group.objects.some((previous) => previous.pathKey === item.pathKey) ? group.objects.find((previous) => previous.pathKey === item.pathKey).subgroupId : 'subgroup-1'
            }))
          });
        const objects = group.objects.map((item) => {
          const value = getValueAtPath(allMonitoringData, item.keyPath) ?? item.value;
          return value === item.value ? item : { ...item, value };
        });
        return objects.every((item, index) => item === group.objects[index]) ? group : { ...group, objects };
      });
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
      return updated.length === current.length && updated.every((group, index) => group === current[index]) ? current : updated;
    });
  }, [allMonitoringData, monitoringObjects, observingResponses]);

  const addMonitoringItem = useCallback(
    (item, groupId = null, destination = 'main', index = 0) => {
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
    },
    [groups, setGroups, sendMessage]
  );

  const togglePendingObject = useCallback(
    (item) => {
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
      } else addMonitoringItem(item);
    },
    [selectedPathSet, groups, setGroups, sendMessage, addMonitoringItem]
  );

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
  }, []);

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

      sendMessage({ ip: group.ip, group: updatedGroup }, 'iba-observe-upload');
    },
    [groups, sendMessage, setGroups]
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
            height: embeddedInInfotainment ? '100%' : '100vh',
            width: '100%',
            boxSizing: 'border-box',
            minWidth: 0,
            minHeight: 0,
            overflow: 'auto',
            bgcolor: 'background.default',
            color: 'text.primary',
            colorScheme: 'dark',
            '& *': { scrollbarColor: '#46566d #171e29', scrollbarWidth: 'thin' }
          }}>
          <Box ref={splitRef} sx={{ flex: 1, minWidth: 0, minHeight: 0, display: 'flex', flexDirection: 'column' }}>
            <Paper variant="outlined" sx={{ flex: 1, minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
              <Box sx={{ px: 2, py: 1.25, display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 2, borderBottom: '1px solid #344154', flexShrink: 0 }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                  <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                    PLC analyzer
                  </Typography>

                {activeView === 'address-book' && (
                    <>
                      <FormControlLabel
                        label="Show system structs"
                        sx={{ m: 0, ml: 1, '& .MuiFormControlLabel-label': { fontSize: 12, whiteSpace: 'nowrap' } }}
                        control={<Switch size="small" checked={showSystemStructs} onChange={(event) => setShowSystemStructs(event.target.checked)} />}
                      />
                      <FormControlLabel
                        label="Read device data"
                        sx={{ m: 0, ml: 1, '& .MuiFormControlLabel-label': { fontSize: 12, whiteSpace: 'nowrap' } }}
                        control={<Switch size="small" checked={readDeviceData} onChange={(event) => setReadDeviceData(event.target.checked)} />}
                      />
                    </>
                  )}
                  </Box>
                  <Box role="status" sx={{ display: 'flex', alignItems: 'center', gap: 0.75, fontSize: 12, color: 'text.secondary', whiteSpace: 'nowrap' }}>
                    <Box component="span" aria-hidden="true" sx={{ width: 9, height: 9, borderRadius: '50%', bgcolor: connected ? '#63df87' : '#f06b75', flexShrink: 0 }} />
                    {connected ? 'Connected' : 'Disconnected'}
                  </Box>
                  <Typography
                    component="span"
                    title="Incoming WebSocket payload (1 kB = 1000 bytes)"
                    sx={{ fontSize: 12, color: 'text.secondary', fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>
                    ↓ {incomingKBps.toFixed(1)} kB/s
                  </Typography>
                </Box>
                <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'nowrap', minWidth: 0, flex: '1 1 580px', overflowX: 'auto', pt: 1, pb: 0.5, '& > button': { minWidth: 'auto', whiteSpace: 'nowrap', px: 1, flexShrink: 0 } }}>
                  
{activeView !== 'fu' && <>
                  <Box
                    component="label"
                    sx={{
                      position: 'relative',
                      display: 'flex',
                      alignItems: 'center',
                      width: 180,
                      minWidth: 100,
                      flex: '0 1 180px',
                      height: 40,
                      px: 0.5,
                      border: '1px solid #617189',
                      borderRadius: 1,
                      m: 0,
                      '&:focus-within': { borderColor: 'primary.main', boxShadow: '0 0 0 1px #8abaff' }
                    }}>
                    <Typography component="span" sx={{ position: 'absolute', top: -9, left: 8, px: 0.5, bgcolor: 'background.paper', color: 'text.secondary', fontSize: 11 }}>
                      {activeView === 'network' ? 'Device name or IP' : activeView === 'program' ? 'Program number or name' : 'DB number or name'}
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

                  <Button variant="contained" disabled={!isValidPlcIp} onClick={() => sendMessage({ ip: plcIp, readDeviceData }, 'iba-address-book')}>
                    Read PLC
                  </Button>
</>}
                  <Box sx={{ display: 'flex', gap: 0.75, ml: 'auto', flexShrink: 0, '& > button': { minWidth: 'auto', whiteSpace: 'nowrap', px: 1 } }}>
                    {['address-book', 'program', 'network', 'graph', 'records', 'fu'].map((view) => (
                    <Button key={view} variant={activeView === view ? 'contained' : 'outlined'} aria-pressed={activeView === view} onClick={() => { if (view !== activeView) setDatabaseFilter(''); setActiveView(view); }}>
                      {({ 'address-book': 'Add. book', network: 'Net', records: 'Rec', fu: 'FU' })[view] || view.toUpperCase()}
                    </Button>
                  ))}
                  </Box>
                </Box>
              </Box>
              <Box sx={{ flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column' }}>
                <Box sx={{ display: activeView === 'fu' ? 'block' : 'none', minHeight: 0, overflow: 'auto' }}><FuSnapshot sendMessage={sendMessage} connected={connected} result={fuSnapshot} catalogs={fuCatalogs} /></Box>
                {activeView === 'address-book' &&
                  (Object.keys(monitoringData).length ? (
                    <MonitoringTable
                      key={selectedSession}
                      data={monitoringData}
                      showSystemStructs={showSystemStructs}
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
                  ))}
                {activeView === 'program' && (
                  <ProgramBlocks
                    wsEndpoint={wsEndpoint}
                    key={selectedSession || 'none'}
                    ip={hasSelectedSession ? selectedSession : null}
                    schemaHash={monitoringObjects[selectedSession]?.schemaHash}
                    responses={programResponses}
                    connected={connected}
                    plcConnected={monitoringObjects[selectedSession]?.connected === true}
                    sendPacket={sendPacket}
                    clientUUID={clientUUID}
                    readingStore={readingStore}
                    filter={databaseFilter}
                  />
                )}
                {activeView === 'network' && <NetworkView key={selectedSession || 'none'} ip={hasSelectedSession ? selectedSession : null}
                  wsEndpoint={wsEndpoint} hasDeviceData={monitoringObjects[selectedSession]?.hasDeviceData} filter={databaseFilter} />}
                {activeView === 'graph' && <LiveMonitoringGraphs groups={groups} readingStore={readingStore} visible />}
                {activeView === 'records' && <RecordedMonitoringGraphs key={selectedRecordingSession?.recordingId} session={selectedRecordingSession} wsEndpoint={wsEndpoint} {...recordedSignals} />}
              </Box>
            </Paper>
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
                gridTemplateRows: activeView === 'fu' ? 'minmax(0, 1fr)' : activeView === 'records' ? 'minmax(0, 1fr) 16px minmax(0, 1fr)' : 'fit-content(50%) 16px minmax(0, 1fr)'
              }}>
              {activeView === 'fu' ? <FuSavedSnapshots sendMessage={sendMessage} connected={connected} history={fuHistory} selectedSnapshotId={fuSnapshot?.snapshotId} /> : <>
              {activeView === 'records' ? (
                <RecordedSessions wsEndpoint={wsEndpoint} selectedRecordingId={selectedRecordingSession?.recordingId} onSelectSession={setSelectedRecordingSession} />
              ) : (
                <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
                  <Typography variant="subtitle1" sx={{ px: 2, py: 1.5, fontWeight: 600, borderBottom: '1px solid #344154', flexShrink: 0, display: 'flex', alignItems: 'center', gap: 1 }}>
                    Open sessions
                    {cacheLoading && (
                      <>
                        <CircularProgress
                          size={16}
                          aria-label="Loading cached sessions"
                          variant={cacheProgress.total ? 'determinate' : 'indeterminate'}
                          value={cacheProgress.total ? (cacheProgress.loaded / cacheProgress.total) * 100 : 0}
                          sx={{ flexShrink: 0 }}
                        />
                        {cacheProgress.total > 0 && (
                          <Typography component="span" variant="caption" aria-live="polite">
                            Loading sessions {cacheProgress.loaded}/{cacheProgress.total}
                          </Typography>
                        )}
                      </>
                    )}
                  </Typography>
                  <Box aria-busy={cacheLoading} sx={{ flex: 1, minHeight: 0, overflow: 'auto', py: 0.5 }}>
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
                            sx={{ width: 14, height: 14, flexShrink: 0 }}
                          />
                          <Box component="span" role="img" aria-label={monitoringObjects[sessionKey]?.hasDeviceData === true ? 'Database with device data' : 'Database'} title={monitoringObjects[sessionKey]?.hasDeviceData === true ? 'Device data included' : 'Device data not included'} sx={{ position: 'relative', display: 'inline-flex', width: 14, height: 14, flexShrink: 0 }}>
                            <Box component="span" className="iba-db-icon is-database" aria-hidden="true" sx={{ width: 14, height: 14 }} />
                            {monitoringObjects[sessionKey]?.hasDeviceData === true && (
                              <Box component="span" aria-hidden="true" sx={{ position: 'absolute', right: -4, bottom: -4, width: 10, height: 10, borderRadius: '50%', bgcolor: '#182230', color: '#63df87', fontSize: 14, fontWeight: 900, lineHeight: '9px', textAlign: 'center' }}>+</Box>
                            )}
                          </Box>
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
                            aria-label={monitoringObjects[sessionKey]?.connected === true ? 'Connected' : 'Disconnected'}
                            title={
                              monitoringObjects[sessionKey]?.connected === true
                                ? 'Connected'
                                : monitoringObjects[sessionKey]?.lastException
                                ? `Disconnected\nLast exception: ${monitoringObjects[sessionKey].lastException}`
                                : 'Disconnected'
                            }
                            sx={{
                              ml: 'auto',
                              width: 14,
                              height: 14,
                              flexShrink: 0,
                              borderRadius: '50%',
                              bgcolor: monitoringObjects[sessionKey]?.connected === true ? '#63df87' : '#f06b75',
                              boxShadow: monitoringObjects[sessionKey]?.connected === true ? '0 0 5px #63df8766' : '0 0 5px #f06b7566'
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
                          <SvgIcon sx={{ fontSize: 14 }} viewBox="0 0 16 16">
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
                          <RefreshIcon sx={{ fontSize: 14 }} />
                        </IconButton>
                        <IconButton
                          size="small"
                          disabled={!connected}
                          aria-label={`Delete session ${sessionKey}`}
                          title={`Delete session ${sessionKey}`}
                          onClick={() => sendMessage({ ip: sessionKey }, 'delete-session')}
                          sx={{ width: 28, height: 28, flexShrink: 0 }}>
                          <DeleteOutlineIcon sx={{ fontSize: 14 }} />
                        </IconButton>
                      </Box>
                    ))}
                    {!sessionKeys.length && (
                      <Typography variant="body2" color="text.secondary" sx={{ p: 2 }}>
                        {cacheLoading ? 'Loading cached sessions...' : 'No open sessions.'}
                      </Typography>
                    )}
                  </Box>
                </Paper>
              )}
              <Box aria-hidden="true" />
              {activeView === 'records' ? (
                <RecordedSignals session={selectedRecordingSession} {...recordedSignals} />
              ) : (
                <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
                  <Typography variant="subtitle1" sx={{ px: 2, py: 1.5, fontWeight: 600, borderBottom: '1px solid #344154' }}>
                    Selected groups
                  </Typography>
                  <Box
                    onDragOver={(event) => {
                      const type = Array.from(event.dataTransfer.types).find((entry) => entry.startsWith('application/x-iba-monitoring-'));
                      if (!type || groups.some((group) => group.ip === type.slice('application/x-iba-monitoring-'.length))) return;
                      event.preventDefault();
                      event.dataTransfer.dropEffect = 'copy';
                    }}
                    onDrop={(event) => {
                      const type = Array.from(event.dataTransfer.types).find((entry) => entry.startsWith('application/x-iba-monitoring-'));
                      if (!type) return;
                      const ip = type.slice('application/x-iba-monitoring-'.length);
                      if (!groups.some((group) => group.ip === ip)) dropMonitoringItem(event, null, ip);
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
                            <IconButton
                              size="small"
                              aria-label={`${group.expanded ? 'Collapse' : 'Expand'} group ${group.ip}`}
                              aria-expanded={!!group.expanded}
                              onClick={() => setGroups((current) => current.map((entry) => (entry.id === group.id ? { ...entry, expanded: !entry.expanded } : entry)))}
                              sx={{ p: 0, flexShrink: 0 }}>
                              <ExpandMoreIcon fontSize="small" sx={{ transform: group.expanded ? 'none' : 'rotate(-90deg)' }} />
                            </IconButton>
                            <Box
                              component="img"
                              src={observedGroupIds.has(group.id) ? comparisonIdentical : comparisonDifferent}
                              alt={observedGroupIds.has(group.id) ? 'Selection hash matches server observing hash' : 'Selection hash differs from server or is unavailable'}
                              title={observedGroupIds.has(group.id) ? 'Selection hash matches server observing hash' : 'Selection hash differs from server or is unavailable'}
                              sx={{ width: 18, height: 18, mr: 0.75, flexShrink: 0 }}
                            />
                            <Box sx={{ flex: 1, minWidth: 0 }}>
                              <Typography variant="body2" sx={{ fontWeight: 700 }}>
                                Group {group.ip} ({group.objects.length})
                              </Typography>
                              {currentIbaState?.observing?.[group.ip]?.recording === true && (
                                <Typography title={currentIbaState.observing[group.ip].recordingId} sx={{ fontSize: 10, color: 'text.secondary' }}>
                                  {currentIbaState.observing[group.ip].recordingId}
                                </Typography>
                              )}
                            </Box>
                            <IconButton
                              size="small"
                              disabled={!connected}
                              aria-label={`Record session ${group.ip}`}
                              aria-pressed={currentIbaState?.observing?.[group.ip]?.recording === true}
                              title={currentIbaState?.observing?.[group.ip]?.recording === true ? 'Recording ongoing' : 'Record session'}
                              onClick={() => sendMessage({ ip: group.ip }, 'record-session')}
                              sx={{ width: 28, height: 28, flexShrink: 0, color: currentIbaState?.observing?.[group.ip]?.recording === true ? '#ff453a' : 'text.secondary' }}>
                              <SvgIcon
                                sx={{
                                  fontSize: 18,
                                  animation: currentIbaState?.observing?.[group.ip]?.recording === true ? 'iba-recording-pulse 1.2s ease-in-out infinite' : 'none',
                                  '@keyframes iba-recording-pulse': {
                                    '0%, 100%': { opacity: 1 },
                                    '50%': { opacity: 0.3 }
                                  },
                                  '@media (prefers-reduced-motion: reduce)': { animation: 'none' }
                                }}
                                viewBox="0 0 24 24">
                                <circle cx="12" cy="12" r="8" />
                              </SvgIcon>
                            </IconButton>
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
              )}
              </>}
            </Box>
          </Box>
        </Box>
      </ReadingStoreContext.Provider>
    </ThemeProvider>
  );
}

export default memo(IBA);
