import { useEffect, useState } from 'react';
import { v4 as uuidv4 } from 'uuid';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Typography from '@mui/material/Typography';
import FormControl from '@mui/material/FormControl';
import InputLabel from '@mui/material/InputLabel';
import Select from '@mui/material/Select';
import MenuItem from '@mui/material/MenuItem';
import Checkbox from '@mui/material/Checkbox';
import FormControlLabel from '@mui/material/FormControlLabel';
import Alert from '@mui/material/Alert';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import Ipv4Input from './Ipv4Input';

export default function FuSnapshot({ sendMessage, connected, result, history, catalogs }) {
  const [ip, setIp] = useState('');
  const [profile, setProfile] = useState('9400-gci');
  const [selections, setSelections] = useState({});
  const [pending, setPending] = useState(null);
  const [error, setError] = useState('');
  const validIp = /^(\d{1,3}\.){3}\d{1,3}$/.test(ip) && ip.split('.').every((part) => Number(part) <= 255);
  const catalog = catalogs?.[profile];
  const parameters = catalog?.items || [];
  const selectedParameters = selections[profile] || parameters.filter((parameter) => parameter.defaultSelected).map((parameter) => parameter.id);
  const toggleParameter = (id) => setSelections((current) => ({ ...current, [profile]: selectedParameters.includes(id) ? selectedParameters.filter((value) => value !== id) : [...selectedParameters, id] }));
  useEffect(() => { if (connected) sendMessage({ profile }, 'iba-fu-parameters'); }, [connected, profile, sendMessage]);
  useEffect(() => { if (connected) sendMessage({}, 'iba-fu-list'); }, [connected, result?.snapshotId, sendMessage]);
  useEffect(() => {
    if (!pending) return undefined;
    if (result?.requestId === pending) { setPending(null); return undefined; }
    const timer = setTimeout(() => { setPending(null); setError('No result received. The result may have been missed; click Snapshot to run a new read.'); }, 20000);
    return () => clearTimeout(timer);
  }, [pending, result]);
  const capture = () => {
    const requestId = uuidv4();
    setError('');
    if (sendMessage({ ip, profile, parameters: selectedParameters, requestId }, 'iba-fu-snapshot')) setPending(requestId);
    else setError('Core connection is unavailable.');
  };
  return (
    <Box sx={{ p: 2, overflow: 'auto', minHeight: 0 }}>
      <Typography variant="h6">FU snapshot</Typography>
      <Typography color="text.secondary" sx={{ fontSize: 13, mb: 2 }}>Read a drive once from the remote core. Results are broadcast and saved separately from PLC sessions. No live monitoring is started.</Typography>
      <Box sx={{ display: 'flex', gap: 2, flexWrap: 'wrap' }}>
      <Box sx={{ width: 230, flexShrink: 0 }}>
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <Typography variant="subtitle2">Saved snapshots</Typography>
          <Button size="small" disabled={!connected} onClick={() => sendMessage({}, 'iba-fu-list')}>Refresh</Button>
        </Box>
        {history?.error && <Alert severity="error">{history.error}</Alert>}
        <Box sx={{ maxHeight: '60vh', overflow: 'auto', display: 'flex', flexDirection: 'column', gap: 0.5 }}>
          {(history?.items || []).map((entry) => <Button key={entry.snapshotId} variant={result?.snapshotId === entry.snapshotId ? 'contained' : 'outlined'} disabled={!connected || !!pending}
            sx={{ textTransform: 'none', textAlign: 'left', justifyContent: 'flex-start' }} onClick={() => { setError(''); sendMessage({ snapshotId: entry.snapshotId }, 'iba-fu-open'); }}>
            <Box><Box>{entry.ip} · {entry.ok ? 'Read' : 'Failed'}</Box><Box sx={{ fontSize: 11 }}>{entry.profile}</Box><Box sx={{ fontSize: 11 }}>{new Date(entry.savedAt).toLocaleString()}</Box></Box>
          </Button>)}
          {!history?.items?.length && <Typography color="text.secondary" variant="caption">No saved FU snapshots.</Typography>}
        </Box>
      </Box>
      <Box sx={{ flex: '1 1 320px', minWidth: 0 }}>
      <Box sx={{ display: 'flex', gap: 1.5, alignItems: 'center', flexWrap: 'wrap', mb: 2 }}>
        <Ipv4Input label="Drive IP address" value={ip} onChange={setIp} />
        <FormControl size="small" sx={{ minWidth: 220 }}>
          <InputLabel id="fu-profile-label">Drive / protocol</InputLabel>
          <Select labelId="fu-profile-label" label="Drive / protocol" value={profile} onChange={(event) => setProfile(event.target.value)} disabled={!!pending}>
            <MenuItem value="i550-gci">i550 · GCI</MenuItem>
            <MenuItem value="9400-gci">9400 · GCI</MenuItem>
          </Select>
        </FormControl>
        <Button variant="contained" onClick={capture} disabled={!connected || !validIp || !selectedParameters.length || !!pending}>{pending ? 'Reading…' : 'Snapshot'}</Button>
      </Box>
      <Typography color="text.secondary" sx={{ fontSize: 12, mb: 1 }}>Requires a reachable GCI parameter service on the drive. Values are in native parameter units; raw bytes are included for verification. MAC parameters depend on the installed communication interface.</Typography>
      {catalog?.error && <Alert severity="error">{catalog.error}</Alert>}
      {!catalog && <Typography variant="caption">{connected ? 'Loading parameters from core…' : 'Connect to the core to load parameters.'}</Typography>}
      <Box sx={{ mb: 2 }}>
        <Typography variant="subtitle2">Parameters to read · {selectedParameters.length} selected</Typography>
        <Button size="small" disabled={!!pending || !parameters.length} onClick={() => setSelections((current) => ({ ...current, [profile]: parameters.filter((parameter) => parameter.defaultSelected).map((parameter) => parameter.id) }))}>Defaults</Button>
        <Button size="small" disabled={!!pending || !parameters.length} onClick={() => setSelections((current) => ({ ...current, [profile]: parameters.map((parameter) => parameter.id) }))}>All</Button>
        <Button size="small" disabled={!!pending} onClick={() => setSelections((current) => ({ ...current, [profile]: [] }))}>None</Button>
        <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(230px, 1fr))' }}>
          {parameters.map((parameter) => <FormControlLabel key={parameter.id} sx={{ '& .MuiFormControlLabel-label': { fontSize: 12 } }}
            control={<Checkbox size="small" checked={selectedParameters.includes(parameter.id)} onChange={() => toggleParameter(parameter.id)} disabled={!!pending} />}
            label={`${parameter.name} (${parameter.address})`} />)}
        </Box>
      </Box>
      {error && <Alert severity="error">{error}</Alert>}
      {result && <>
        <Typography sx={{ mt: 2 }}>{result.ip} · {result.profile} · {new Date(result.completedAt).toLocaleString()}</Typography>
        {result.error && <Alert severity="error" sx={{ my: 1 }}>{result.error}</Alert>}
        {result.archiveError && <Alert severity="warning" sx={{ my: 1 }}>{result.archiveError}</Alert>}
        {!result.ok && !result.error && <Alert severity="warning">No parameter was read successfully.</Alert>}
        <Table size="small" aria-label="FU snapshot readings">
          <TableHead><TableRow>{['Parameter', 'Address', 'Value', 'Unit', 'Raw / error'].map((label) => <TableCell key={label}>{label}</TableCell>)}</TableRow></TableHead>
          <TableBody>{(result.values || []).map((value) => <TableRow key={value.address}>
            <TableCell>{value.name}</TableCell><TableCell>{value.address}</TableCell><TableCell>{value.error ? 'UNKNOWN' : String(value.value ?? 'UNKNOWN')}</TableCell>
            <TableCell>{value.unit || 'raw'}</TableCell><TableCell sx={{ fontFamily: 'monospace', overflowWrap: 'anywhere' }}>{value.error || value.rawHex}</TableCell>
          </TableRow>)}</TableBody>
        </Table>
        <Typography color="text.secondary" sx={{ mt: 1, fontSize: 12 }}>{result.note}</Typography>
        <Box component="details" sx={{ mt: 1 }}><summary>Raw snapshot JSON</summary><Box component="pre" sx={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', fontSize: 11 }}>{JSON.stringify(result, null, 2)}</Box></Box>
      </>}
      </Box>
      </Box>
    </Box>
  );
}
