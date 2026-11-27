import { useCallback, useEffect, useRef, useState } from 'react';
import axios from 'axios';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import CircularProgress from '@mui/material/CircularProgress';
import Dialog from '@mui/material/Dialog';
import DialogContent from '@mui/material/DialogContent';
import DialogTitle from '@mui/material/DialogTitle';
import IconButton from '@mui/material/IconButton';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import Typography from '@mui/material/Typography';
import CloseIcon from '@mui/icons-material/Close';
import SearchIcon from '@mui/icons-material/Search';
import RefreshIcon from '@mui/icons-material/Refresh';
import LadderDiagram from './LadderDiagram';
import { captureProgramSnapshot } from './captureProgramSnapshot';
import { getIbaApiUrl } from './ibaApi';
import { programBlockType } from './ladder.generated';
import { openProgramCall, programCallTitle } from './programCallNavigation';
import { findTimerWriters } from './timerNavigation';

function SnapshotDetails({ snapshot, onRefresh, onClear, connected }) {
  const target = snapshot.nodes[snapshot.coilId];
  const contacts = Object.values(snapshot.nodes).filter((node) => node.kind === 'CONTACT');
  const unavailable = Object.values(snapshot.samples).filter((sample) => sample.state === 'UNKNOWN');
  return (
    <Box sx={{ p: 1.5, mb: 2, border: '1px solid #617189', borderRadius: 1 }}>
      <Box sx={{ display: 'flex', gap: 1, alignItems: 'center', flexWrap: 'wrap' }}>
        <Typography sx={{ fontWeight: 600, flex: 1 }}>
          Why {target?.operand?.name || 'this coil'}? Expected: {target?.expectedValue} · Observed: {target?.operand?.state || 'UNKNOWN'}
        </Typography>
        <Button size="small" disabled={!connected} onClick={onRefresh}>
          Capture again
        </Button>
        <Button size="small" onClick={onClear}>
          Clear snapshot
        </Button>
      </Box>
      <Typography color="text.secondary" sx={{ mt: 0.5, fontSize: 12 }}>
        Captured {new Date(snapshot.capturedAt).toLocaleString()}. These are the latest observed samples and may span PLC scans. An inline coil passes power onward; its stored value does not gate the
        next coil.
      </Typography>
      {snapshot.blockingContactIds.length > 0 && (
        <Typography sx={{ mt: 1, color: '#ff9e9e', fontSize: 13 }}>
          Contacts blocking the traced paths: {snapshot.blockingContactIds.map((id) => snapshot.nodes[id].operand?.name || id).join(', ')}. Parallel paths are alternatives.
        </Typography>
      )}
      {unavailable.length > 0 && (
        <Typography sx={{ mt: 1, color: 'warning.main', fontSize: 12 }}>
          Unknown readings: {unavailable.map((sample) => sample.name + ' (' + sample.reason + ')').join(', ')}. Observe these signals in the address book, then capture again.
        </Typography>
      )}
      {snapshot.issues.length > 0 && (
        <Typography color="warning.main" sx={{ mt: 1, fontSize: 12 }}>
          {snapshot.issues.join(' · ')}
        </Typography>
      )}
      {contacts.length > 0 && (
        <Table size="small" aria-label="Upstream contact snapshot">
          <TableHead>
            <TableRow>
              <TableCell>Contact</TableCell>
              <TableCell>Address</TableCell>
              <TableCell>Observed</TableCell>
              <TableCell>Closes when</TableCell>
              <TableCell>Conducts</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {contacts.map((node) => (
              <TableRow key={node.id}>
                <TableCell>{node.operand?.name || node.id}</TableCell>
                <TableCell>{node.operand?.address}</TableCell>
                <TableCell>{node.operand?.state || 'UNKNOWN'}</TableCell>
                <TableCell>{node.negated ? 'OFF (negated)' : 'ON'}</TableCell>
                <TableCell>{node.condition}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </Box>
  );
}

export default function ProgramBlocks({ ip, schemaHash, responses, connected, plcConnected, sendPacket, clientUUID, readingStore, wsEndpoint, filter = '' }) {
  const captureVersion = useRef(0);
  const networkViews = useRef(new Map());
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const [selectedId, setSelectedId] = useState(null);
  const [snapshot, setSnapshot] = useState(null);
  const [callStack, setCallStack] = useState([]);
  const [openingCall, setOpeningCall] = useState(false);
  const [pendingTimer, setPendingTimer] = useState(null);
  const response = responses[ip];
  const programs = response?.items || [];
  const selected = callStack.at(-1) || programs.find((program) => program.relationId === selectedId);
  const request = useCallback(() => {
    if (!ip || !connected) return;
    if (sendPacket({ identifier: 'request-data', clientUUID, type: 'programs', ip })) {
      setPending(true);
      setError('');
    }
  }, [ip, connected, sendPacket, clientUUID]);
  useEffect(() => {
    request();
  }, [request, schemaHash]);
  useEffect(() => {
    if (response) {
      setPending(false);
      setError('');
    }
  }, [response]);
  useEffect(() => {
    if (!connected || pending || !response || programs.length || response.addressBookReady !== false) return undefined;
    const retry = setTimeout(request, 3000);
    return () => clearTimeout(retry);
  }, [connected, pending, response, programs.length, request]);
  useEffect(() => {
    if (!pending) return undefined;
    const timeout = setTimeout(() => {
      setPending(false);
      setError('No program response received. Check the core connection and refresh.');
    }, 10000);
    return () => clearTimeout(timeout);
  }, [pending]);
  useEffect(() => {
    captureVersion.current++;
    setSnapshot(null);
  }, [selected]);
  const capture = async (network, coilId) => {
    const version = ++captureVersion.current;
    try {
      const captured = await captureProgramSnapshot({ program: selected, network, coilId,
        readSymbol: address => readingStore.get(ip, address), connected: connected && plcConnected,
        post: (endpoint, data) => axios.post(getIbaApiUrl(endpoint, wsEndpoint).toString(), { ip, ...data }, { withCredentials: false }) });
      if (version === captureVersion.current) { setSnapshot(captured); setError(''); }
    } catch (failure) {
      if (version === captureVersion.current) setError(failure.response?.data?.error || failure.message);
    }
  };
  const openCall = async (network, elementId) => {
    if (openingCall) return;
    setOpeningCall(true);
    try {
      const program = await openProgramCall({ program: selected, network, elementId,
        post: (endpoint, data) => axios.post(getIbaApiUrl(endpoint, wsEndpoint).toString(), { ip, ...data }, { withCredentials: false }) });
      setCallStack(stack => [...stack, program]); setSnapshot(null); setError('');
    } catch (failure) { setError(failure.response?.data?.error || failure.message); }
    finally { setOpeningCall(false); }
  };
  const openWriter = (refId, elementId) => {
    const network = selected.networks.find(item => item.refId === refId);
    if (network) { capture(network, elementId); networkViews.current.get(refId)?.scrollIntoView({ block: 'start', behavior: 'smooth' }); }
  };
  const query = filter.trim().toLowerCase();
  const openTimer = (network, id) => {
    const symbol = selected.symbols?.[network.elements[id].operandRefs?.operand];
    const writers = findTimerWriters(programs, symbol);
    if (writers.length !== 1) { setError(writers.length ? 'Multiple timer definitions found; inspect their writer networks.' : 'No timer definition found in the loaded programs.'); return; }
    setPendingTimer(writers[0]); setSnapshot(null); setSelectedId(writers[0].program.relationId);
  };
  useEffect(() => {
    const target = pendingTimer;
    if (!target || selected?.relationId !== target.program.relationId) return;
    setPendingTimer(null); capture(target.network, target.elementId);
  }, [selected, pendingTimer]);
  const visible = programs.filter((program) => !query || [program.name, program.blockNumber, programBlockType(program) + program.blockNumber].some((value) => String(value).toLowerCase().includes(query)));
  if (!ip) return <Box sx={{ p: 3, color: 'text.secondary' }}>Select an open session to view its program blocks.</Box>;
  return (
    <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto' }}>
      <Box sx={{ px: 2, py: 1, display: 'flex', alignItems: 'center', gap: 1 }}>
        <Typography sx={{ flex: 1, fontSize: 13 }}>Program blocks · {ip}</Typography>
        {pending && <CircularProgress size={18} aria-label="Loading program blocks" />}
        <Button startIcon={<RefreshIcon />} disabled={!connected || pending} onClick={request}>
          Refresh
        </Button>
      </Box>
      {!connected && (
        <Typography color="warning.main" sx={{ px: 2, pb: 1 }}>
          Disconnected. Showing the last received program definitions.
        </Typography>
      )}
      {error && (
        <Typography color="error" sx={{ px: 2, pb: 1 }}>
          {error}
        </Typography>
      )}
      <Table size="small" aria-label="Program blocks">
        <TableHead>
          <TableRow>
            <TableCell>Block</TableCell>
            <TableCell>Name</TableCell>
            <TableCell>Networks</TableCell>
            <TableCell align="right">Diagram</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {visible.map((program) => (
            <TableRow key={program.relationId} hover>
              <TableCell>{programBlockType(program)}{program.blockNumber}</TableCell>
              <TableCell>{program.name}</TableCell>
              <TableCell>{program.networks.length}</TableCell>
              <TableCell align="right">
                <IconButton
                  aria-label={'Open ladder diagram for ' + program.name}
                  onClick={() => {
                    setCallStack([]);
                    setSnapshot(null);
                    setSelectedId(program.relationId);
                  }}>
                  <SearchIcon />
                </IconButton>
              </TableCell>
            </TableRow>
          ))}
          {!pending && !visible.length && (
            <TableRow>
              <TableCell colSpan={4} sx={{ py: 3, color: 'text.secondary' }}>
                {query ? 'No matching program blocks.' : response?.addressBookReady === false ? 'Reading the PLC address book. Program blocks will refresh automatically.' : 'No decoded program blocks were returned. Refresh after reading the PLC address book.'}
              </TableCell>
            </TableRow>
          )}
        </TableBody>
      </Table>
      <Dialog open={Boolean(selected)} onClose={() => { setSelectedId(null); setCallStack([]); }} fullWidth maxWidth="xl" scroll="paper" aria-labelledby="program-diagram-title">
        <DialogTitle id="program-diagram-title" sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
          <Box component="span" sx={{ flex: 1 }}>
            {selected?.name} · {ip}
          </Box>
          <IconButton aria-label="Close ladder diagram" onClick={() => { setSelectedId(null); setCallStack([]); }}>
            <CloseIcon />
          </IconButton>
        </DialogTitle>
        <DialogContent dividers sx={{ minHeight: '65vh' }}>
          {callStack.length > 0 && <Button onClick={() => { setCallStack(stack => stack.slice(0, -1)); setSnapshot(null); }}>Back to caller</Button>}
          {openingCall && <CircularProgress size={18} />}
          <Typography color="text.secondary" sx={{ mb: 2, fontSize: 13 }}>
            Click a coil to capture and trace its upstream signals. Dotted blue indicates power OFF or an unavailable reading.
          </Typography>
          {selected && snapshot && (
            <SnapshotDetails
              snapshot={snapshot}
              connected={connected && plcConnected}
              onClear={() => setSnapshot(null)}
              onRefresh={() => {
                const network = selected.networks.find((item) => item.refId === snapshot.networkRefId);
                if (network) capture(network, snapshot.coilId);
              }}
            />
          )}
          {selected?.networks.map((network) => (
            <Box key={network.refId} ref={element => { if (element) networkViews.current.set(network.refId, element); else networkViews.current.delete(network.refId); }}><LadderDiagram program={selected} network={network} snapshot={snapshot?.networkRefId === network.refId ? snapshot : null} onSelectCoil={capture} onSelectTimer={openTimer} onSelectCall={openCall} onSelectWriter={openWriter} /></Box>
          ))}
          {selected && !selected.networks.length && <Typography color="text.secondary">No ladder networks were decoded for this block.</Typography>}
        </DialogContent>
      </Dialog>
    </Box>
  );
}
