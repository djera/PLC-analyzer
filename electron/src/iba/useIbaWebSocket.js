import { useCallback, useEffect, useRef, useState } from 'react';
import { v4 as uuidv4 } from 'uuid';
import pako from 'pako';
import { createReadingStore } from './readingStore';
import { ACTUAL_VALUES_ENCODING, decodeActualValues } from './actualValuesProtocol';
import { startGraphDiagnostics } from './graphDiagnostics';
import normalizeSubgroups from './normalizeSubgroups';
import { applyPackedInspection, mergePackedInspection } from './peekItem';
import { getSchemaCacheVersions, serializeMonitoringCache, readSessionCache, writeSessionCache } from './sessionCache';

export function decodeSessionData(payload) {
  let session = payload;
  if (typeof payload === 'string') {
    const bytes = Uint8Array.from(atob(payload), (character) => character.charCodeAt(0));
    session = JSON.parse(pako.ungzip(bytes, { to: 'string' }));
  }
  if (!session || typeof session !== 'object' || Array.isArray(session)) throw new Error('Invalid IBA session object');
  return session;
}

export default function useIbaWebSocket() {
  //useEffect(startGraphDiagnostics, []);
  const [clientUUID] = useState(() => uuidv4());
  const [fuSnapshot, setFuSnapshot] = useState(null);
  const [fuHistory, setFuHistory] = useState({ items: [], error: '' });
  const [fuCatalogs, setFuCatalogs] = useState({});
  const [currentSchema] = useState(0);
  const [sessions, setSessions] = useState({});
  const [groups, setGroups] = useState([]);
  const [cacheReady, setCacheReady] = useState(false);
  const [cacheProgress, setCacheProgress] = useState({ loaded: 0, total: 0 });
  const cacheReadFailed = useRef(false);
  const [endpoint] = useState(() => {
    const url = new URL((window.ibaDesktop?.endpoint || process.env.REACT_APP_IBA_LOCALHOST?.trim()) || '/iba/ws', window.location.origin);
    if (url.protocol === 'http:') url.protocol = 'ws:';
    else if (url.protocol === 'https:') url.protocol = 'wss:';
    return url;
  });
  const savedCache = useRef({ schemas: null, monitoring: null });
  const cacheWrites = useRef(Promise.resolve());
  const [readingStore] = useState(createReadingStore);
  useEffect(() => readingStore.startStaleChecks(), [readingStore]);
  const sessionsRef = useRef(sessions);
  const updateSessions = useCallback((update) => {
    const previous = sessionsRef.current;
    const received = typeof update === 'function' ? update(previous) : update;
    let next = received;
    for (const [ip, session] of Object.entries(received)) {
      const hydrated = mergePackedInspection(previous[ip], session);
      if (hydrated !== session) {
        if (next === received) next = { ...received };
        next[ip] = hydrated;
      }
    }
    sessionsRef.current = next;
    setSessions(next);
  }, []);
  useEffect(() => {
    let cancelled = false;
    let timer;
    const frame = requestAnimationFrame(() => {
      timer = setTimeout(() => {
        readSessionCache((window.ibaDesktop?.cacheHost || endpoint.host), {
          isCancelled: () => cancelled,
          onProgress: (progress) => {
            if (!cancelled) setCacheProgress(progress);
          },
          onRestore: (cached) => {
            if (cancelled) return;
            updateSessions((current) => ({ ...current, ...cached.sessions }));
            setGroups((current) => [...current, ...cached.groups]);
          }
        })
          .then((cached) => {
            if (cancelled || !cached) return;
            savedCache.current = { schemas: cached.schemaCacheVersions, monitoring: cached.monitoringCache ?? null };
            const order = new Map(cached.groupOrder.map((id, index) => [id, index]));
            setGroups((current) => {
              const sorted = [...current].sort((a, b) => (order.get(a.id) ?? Infinity) - (order.get(b.id) ?? Infinity));
              return sorted.every((group, index) => group === current[index]) ? current : sorted;
            });
          })
          .catch((error) => {
            cacheReadFailed.current = true;
            console.warn('Unable to restore IBA cache', error);
          })
          .finally(() => {
            if (!cancelled) setCacheReady(true);
          });
      }, 500);
    });
    return () => {
      cancelled = true;
      cancelAnimationFrame(frame);
      clearTimeout(timer);
    };
  }, [endpoint, updateSessions]);
  useEffect(() => {
    if (!cacheReady || cacheReadFailed.current) return;
    const schemaVersions = getSchemaCacheVersions(sessions);
    const changedIps = Object.keys(schemaVersions).filter((ip) => schemaVersions[ip] !== savedCache.current.schemas?.[ip]);
    const removedIps = Object.keys(savedCache.current.schemas ?? {}).filter((ip) => !Object.prototype.hasOwnProperty.call(schemaVersions, ip));
    const monitoring = serializeMonitoringCache(sessions, groups);
    const updates = {};
    if (savedCache.current.schemas === null || changedIps.length || removedIps.length) {
      updates.schemas = Object.fromEntries(changedIps.map((ip) => [ip, sessions[ip]]));
      updates.schemaIps = Object.keys(sessions).sort();
      updates.removedIps = removedIps;
    }
    if (monitoring !== savedCache.current.monitoring) updates.monitoring = monitoring;
    if (!Object.keys(updates).length) return;
    savedCache.current = { schemas: schemaVersions, monitoring };
    cacheWrites.current = cacheWrites.current
      .then(() => writeSessionCache((window.ibaDesktop?.cacheHost || endpoint.host), updates))
      .catch((error) => {
        savedCache.current = { schemas: null, monitoring: null };
        console.warn('Unable to save IBA cache', error);
      });
  }, [sessions, groups, cacheReady, endpoint]);
  const [observingResponses, setObservingResponses] = useState({});
  const [programResponses, setProgramResponses] = useState({});
  const [ws, setWs] = useState({ 'current-iba-state': null });
  const [connected, setConnected] = useState(false);
  const [incomingKBps, setIncomingKBps] = useState(0);
  const socketRef = useRef(null);
  const sendPacket = useCallback((message) => {
    const socket = socketRef.current;
    if (!socket || socket.readyState !== WebSocket.OPEN) return false;
    socket.send(JSON.stringify(message));
    return true;
  }, []);
  const sendMessage = useCallback(
    (data, identifier) => {
      const socket = socketRef.current;
      if (!socket || socket.readyState !== WebSocket.OPEN) {
        console.warn('IBA WebSocket is not connected; message not sent:', identifier);
        return false;
      }
      socket.send(JSON.stringify({ identifier, clientUUID, data }));
      return true;
    },
    [clientUUID]
  );
  useEffect(() => {
    if (!cacheReady) return undefined;
    const url = endpoint.toString();

    let disposed = false;
    let watchdog;
    let retry;
    let throughputTimer;
    let receivedBytes = 0;
    let throughputStartedAt = 0;
    const textEncoder = new TextEncoder();
    let detach = () => {};
    const disconnect = () => {
      clearTimeout(watchdog);
      clearInterval(throughputTimer);
      receivedBytes = 0;
      setIncomingKBps(0);
      detach();
      const socket = socketRef.current;
      socketRef.current = null;
      setConnected(false);
      if (socket && (socket.readyState === WebSocket.CONNECTING || socket.readyState === WebSocket.OPEN)) socket.close();
    };
    const reconnect = () => {
      if (disposed) return;
      disconnect();
      clearTimeout(retry);
      retry = setTimeout(connect, 2000);
    };
    const resetWatchdog = () => {
      clearTimeout(watchdog);
      watchdog = setTimeout(reconnect, 10000);
    };
    function connect() {
      if (disposed) return;
      let socket;
      try {
        socket = new WebSocket(url);
        socket.binaryType = 'arraybuffer';
        socketRef.current = socket;
      } catch (error) {
        console.error('Unable to create IBA WebSocket', error);
        retry = setTimeout(connect, 2000);
        return;
      }

      let protobufDisabled = false;
      const handleOpen = () => {
        receivedBytes = 0;
        throughputStartedAt = performance.now();
        throughputTimer = setInterval(() => {
          const now = performance.now();
          const elapsedSeconds = (now - throughputStartedAt) / 1000;
          if (elapsedSeconds > 0) setIncomingKBps(receivedBytes / 1000 / elapsedSeconds);
          receivedBytes = 0;
          throughputStartedAt = now;
        }, 1000);
        setConnected(true);
        resetWatchdog();
        sendMessage({ currentSchema, actualValuesEncoding: ACTUAL_VALUES_ENCODING }, 'iba-connect');
      };

      socket.addEventListener('open', handleOpen);
      const handleMessage = (event) => {
        receivedBytes += typeof event.data === 'string' ? textEncoder.encode(event.data).byteLength : event.data.byteLength;
        if (event.data === 'ping') {
          if (socket.readyState === WebSocket.OPEN) socket.send('pong');
          return;
        }
        let message;
        try {
          message = typeof event.data === 'string' ? JSON.parse(event.data) : decodeActualValues(event.data);
        } catch (error) {
          console.warn('Invalid IBA WebSocket message', error);
          if (event.data instanceof ArrayBuffer && !protobufDisabled) {
            protobufDisabled = true;
            sendMessage({ currentSchema, actualValuesEncoding: 'json' }, 'iba-connect');
          }
          return;
        }
        if (message?.identifier === 'fu-parameters') {
          if (message.profile) setFuCatalogs((current) => ({ ...current, [message.profile]: { items: message.data || [], error: message.error || '' } }));
          return;
        }
        if (message?.identifier === 'fu-snapshot-list') {
          setFuHistory({ items: message.data || [], error: message.error || '' });
          return;
        }
        if (message?.identifier === 'fu-snapshot-open') {
          if (message.error) setFuHistory((current) => ({ ...current, error: message.error }));
          else setFuSnapshot(message.data);
          return;
        }
        if (message?.identifier === 'fu-snapshot') {
          setFuSnapshot(message.data);
          return;
        }
        if (message?.identifier === 'ping') {
          sendMessage({}, 'pong');
          return;
        }
        if (message?.identifier === 'actual-values') {
          readingStore.receive(message, sessionsRef.current);
          return;
        }
        if (message?.identifier === 'request-data') {
          if (message.clientUUID !== clientUUID || typeof message.ip !== 'string' || !message.ip.trim()) return;
          const { ip, data, dataType } = message;
          if (dataType === 'programs' && Array.isArray(data)) {
            setProgramResponses((current) => ({ ...current, [ip]: { items: data, receivedAt: Date.now(), addressBookReady: message.addressBookReady } }));
          } else if (dataType === 'session') {
            try {
              const session = decodeSessionData(data);
              readingStore.seed(ip, session);
              updateSessions((current) => ({ ...current, [ip]: session }));
            } catch (error) {
              console.warn('Unable to decode IBA session data', error);
            }
          } else if (dataType === 'observing' && Array.isArray(data)) {
            readingStore.seed(ip, data);
            updateSessions((current) => ({ ...current, [ip]: { ...current[ip], observingList: data } }));
            setObservingResponses((current) => ({ ...current, [ip]: data }));
          }
          return;
        }
        if (message?.identifier === 'current-state') {
          const state = message.data;
          resetWatchdog();
          if (
            state &&
            typeof state === 'object' &&
            !Array.isArray(state) &&
            (Object.prototype.hasOwnProperty.call(state, 'sessionManager') || Object.prototype.hasOwnProperty.call(state, 'sessionManagerhash')) &&
            state.sessions &&
            typeof state.sessions === 'object' &&
            !Array.isArray(state.sessions)
          ) {
            updateSessions((current) => {
              const ips = Object.keys(state.sessions);
              const hasSession = (ip) => Object.prototype.hasOwnProperty.call(current, ip);
              let changed = ips.length !== Object.keys(current).length;
              const next = Object.fromEntries(
                ips.map((ip) => {
                  const exists = hasSession(ip);
                  const previous = exists ? current[ip] : { schemaHash: 0 };
                  const session = applyPackedInspection(previous, state.sessions[ip]?.packedInspection);
                  if (session !== previous) changed = true;
                  const connectionState = state.sessions[ip]?.connectionState;
                  const connected = state.sessions[ip]?.connected === true;
                  const lastException = state.sessions[ip]?.lastException ?? '';
                  const hasDeviceData = state.sessions[ip]?.hasDeviceData === true;
                  if (!exists || session.connectionState !== connectionState || session.connected !== connected || session.lastException !== lastException || session.hasDeviceData !== hasDeviceData) {
                    changed = true;
                    return [ip, { ...session, connectionState, connected, lastException, hasDeviceData }];
                  }
                  return [ip, session];
                })
              );
              return changed ? next : current;
            });
            setGroups(normalizeSubgroups);
            setWs((current) => ({ ...current, 'current-iba-state': state }));
          }
          return;
        }
        if (message?.identifier !== 'latestSnapshot') return;
        const nextSessions = message.data?.map?.sessions;
        if (nextSessions && typeof nextSessions === 'object' && !Array.isArray(nextSessions)) {
          Object.entries(nextSessions).forEach(([ip, session]) => readingStore.seed(ip, session));
          console.log('next sessions', nextSessions);
          updateSessions(nextSessions);
        }
      };
      socket.addEventListener('message', handleMessage);
      socket.addEventListener('close', reconnect);
      socket.addEventListener('error', reconnect);
      detach = () => {
        socket.removeEventListener('open', handleOpen);
        socket.removeEventListener('message', handleMessage);
        socket.removeEventListener('close', reconnect);
        socket.removeEventListener('error', reconnect);
      };
      resetWatchdog();
    }
    connect();

    return () => {
      disposed = true;
      clearTimeout(retry);
      disconnect();
    };
  }, [clientUUID, currentSchema, sendMessage, readingStore, updateSessions, cacheReady, endpoint]);
  return {
    sendMessage,
    sendPacket,
    sessions,
    groups,
    setGroups,
    observingResponses,
    programResponses,
    fuSnapshot,
    fuHistory,
    fuCatalogs,
    ws,
    connected,
    incomingKBps,
    clientUUID,
    readingStore,
    cacheLoading: !cacheReady,
    cacheProgress,
    wsEndpoint: endpoint.toString()
  };
}
