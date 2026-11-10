import { useEffect, useState } from 'react';
import axios from 'axios';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import CircularProgress from '@mui/material/CircularProgress';
import Dialog from '@mui/material/Dialog';
import DialogContent from '@mui/material/DialogContent';
import DialogTitle from '@mui/material/DialogTitle';
import Paper from '@mui/material/Paper';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import Typography from '@mui/material/Typography';
import MemoryIcon from '@mui/icons-material/Memory';
import LanIcon from '@mui/icons-material/Lan';
import SettingsEthernetIcon from '@mui/icons-material/SettingsEthernet';
import RefreshIcon from '@mui/icons-material/Refresh';
import { getIbaApiUrl } from './ibaApi';

const idLabel = (node) => `HW ${node.hardwareId ?? '—'} · ${node.relationId == null ? '—' : `0x${Number(node.relationId).toString(16).toUpperCase()}`}`;
const branch = { ml: { xs: 1, sm: 3 }, pl: { xs: 1.5, sm: 3 }, borderLeft: '2px solid', borderColor: 'primary.main', py: 1.5 };

function Ports({ ports = [] }) {
  return <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 0.75, mt: 1 }}>
    {ports.map((port) => <Chip key={port.relationId} size="small" variant="outlined" icon={<SettingsEthernetIcon />}
      label={`${port.name} · HW ${port.hardwareId ?? '—'}`} title={`${idLabel(port)}; physical neighbor unknown`} />)}
  </Box>;
}

function DeviceMap({ devices = [], filter, onSelect }) {
  const query = filter.trim().toLowerCase();
  const visible = devices.filter((device) => `${device.name} ${device.ipAddress || ''} ${device.hardwareId ?? ''}`.toLowerCase().includes(query));
  return <>
    <Typography color="text.secondary" sx={{ fontSize: 12, mb: 1 }}>{query ? `${visible.length} of ` : ''}{devices.length} assigned devices</Typography>
    <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(min(100%, 220px), 1fr))', gap: 1.5 }}>
      {visible.map((device) => <Button key={device.relationId} variant="outlined" onClick={() => onSelect(device)}
        sx={{ textTransform: 'none', textAlign: 'left', justifyContent: 'flex-start', p: 1.5, minWidth: 0, color: 'text.primary', borderColor: 'divider', bgcolor: 'background.paper' }}>
        <Box sx={{ minWidth: 0, overflowWrap: 'anywhere' }}>
          <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}><MemoryIcon fontSize="small" color="primary" /><Typography component="span" sx={{ fontSize: 13, fontWeight: 600 }}>{device.name || 'Unnamed device'}</Typography></Box>
          <Typography sx={{ mt: 0.5, fontFamily: 'monospace', fontSize: 13 }}>{device.ipAddress || 'IP not available'}</Typography>
          <Typography color="text.secondary" sx={{ fontSize: 11, mt: 0.5 }}>HW {device.hardwareId ?? '—'} · {device.ports?.length || 0} ports</Typography>
        </Box>
      </Button>)}
    </Box>
    {!visible.length && <Typography color="text.secondary">{query ? 'No devices match the filter.' : 'No devices assigned in this hardware snapshot.'}</Typography>}
  </>;
}

export function NetworkMap({ data, filter = '' }) {
  const [selectedInterface, setSelectedInterface] = useState(null);
  const [selectedDevice, setSelectedDevice] = useState(null);
  return <>
    <Typography color="text.secondary" sx={{ fontSize: 12, mb: 2 }}>Logical interface and network membership from the hardware snapshot. Lines do not represent physical cables; port neighbors and online device status are unknown.</Typography>
    {(data.controllers || []).map((controller) => {
      const interfaces = controller.interfaces || [];
      const active = interfaces.find((item) => item.relationId === selectedInterface)
        || interfaces.find((item) => item.ioSystems?.length) || interfaces[0];
      return <Box key={controller.relationId} sx={{ mb: 3 }}>
        <Paper variant="outlined" sx={{ p: 2, display: 'flex', alignItems: 'center', gap: 1.5, overflowWrap: 'anywhere' }}>
          <MemoryIcon color="primary" />
          <Box><Typography sx={{ fontWeight: 600 }}>{controller.name || 'PLC'}</Typography><Typography sx={{ fontSize: 13 }}>{data.ip} · {idLabel(controller)}</Typography></Box>
        </Paper>
        <Box sx={branch}>
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
            {interfaces.map((item) => <Button key={item.relationId} variant={active === item ? 'contained' : 'outlined'}
              aria-pressed={active === item} onClick={() => setSelectedInterface(item.relationId)}
              sx={{ textTransform: 'none', textAlign: 'left', display: 'block', minWidth: 0, p: 1.5, overflowWrap: 'anywhere' }}>
              <Typography sx={{ fontWeight: 600, fontSize: 13 }}>{item.name}</Typography>
              <Typography sx={{ fontSize: 12 }}>{item.ipAddress || 'IP not available'} · HW {item.hardwareId ?? '—'}</Typography>
            </Button>)}
          </Box>
          {active && <>
            <Ports ports={active.ports} />
            <Box sx={branch}>
              {(active.networks || []).map((network) => <Paper key={network.relationId} variant="outlined" sx={{ p: 1.5, mb: 1.5, display: 'flex', gap: 1.5, alignItems: 'center' }}>
                <LanIcon color="primary" /><Box><Typography sx={{ fontWeight: 600, fontSize: 14 }}>{network.name || 'Ethernet network'}</Typography>
                  <Typography color="text.secondary" sx={{ fontSize: 12 }}>Ethernet subnet · {idLabel(network)}</Typography></Box>
              </Paper>)}
              {(active.ioSystems || []).map((system) => <Box key={system.relationId} sx={{ mt: 2 }}>
                <Box sx={{ display: 'flex', gap: 1, alignItems: 'center', mb: 1 }}><LanIcon color="primary" /><Typography sx={{ fontWeight: 600 }}>{system.name || 'PROFINET IO-System'}</Typography></Box>
                <Typography color="text.secondary" sx={{ fontSize: 12, mb: 1 }}>{idLabel(system)}</Typography>
                <Box sx={branch}><DeviceMap devices={system.devices} filter={filter} onSelect={setSelectedDevice} /></Box>
              </Box>)}
              {!active.networks?.length && !active.ioSystems?.length && <Typography color="text.secondary" sx={{ fontSize: 13 }}>No logical network assignment found for this interface.</Typography>}
            </Box>
          </>}
        </Box>
      </Box>;
    })}
    {!!data.unassignedDevices?.length && <Box sx={{ mt: 2 }}><Typography sx={{ mb: 1 }}>Devices without a resolved interface assignment</Typography>
      <DeviceMap devices={data.unassignedDevices} filter={filter} onSelect={setSelectedDevice} /></Box>}
    {!data.controllers?.length && !data.unassignedDevices?.length && <Typography color="text.secondary">No interface or device mappings were found in this hardware snapshot.</Typography>}
    <Dialog open={!!selectedDevice} onClose={() => setSelectedDevice(null)} maxWidth="md" fullWidth>
      <DialogTitle sx={{ overflowWrap: 'anywhere' }}>{selectedDevice?.name}</DialogTitle>
      <DialogContent>
        <Typography>{selectedDevice?.ipAddress || 'IP not available'} · {selectedDevice && idLabel(selectedDevice)}</Typography>
        <Ports ports={selectedDevice?.ports} />
        <Typography color="text.secondary" sx={{ fontSize: 12, my: 2 }}>Physical port-to-port connections are not established by this snapshot.</Typography>
        {!!selectedDevice?.ioMappings?.length && <Box sx={{ overflowX: 'auto' }}><Table size="small" aria-label="Device IO mappings">
          <TableHead><TableRow>{['Module', 'Direction', 'IO address', 'HW_IO'].map((label) => <TableCell key={label}>{label}</TableCell>)}</TableRow></TableHead>
          <TableBody>{selectedDevice.ioMappings.map((mapping, index) => <TableRow key={index}><TableCell>{mapping.name}</TableCell><TableCell>{mapping.direction}</TableCell>
            <TableCell>{mapping.ioAddress}–{mapping.ioAddress + mapping.byteLength - 1}</TableCell><TableCell>{mapping.hwIo}</TableCell></TableRow>)}</TableBody>
        </Table></Box>}
        <Button sx={{ mt: 2 }} onClick={() => setSelectedDevice(null)}>Close</Button>
      </DialogContent>
    </Dialog>
  </>;
}

export default function NetworkView({ ip, wsEndpoint, hasDeviceData, filter = '' }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [reload, setReload] = useState(0);
  useEffect(() => {
    setData(null); setError(''); setLoading(false);
    if (!ip) return undefined;
    let cancelled = false;
    const controller = new AbortController();
    setLoading(true);
    const url = getIbaApiUrl('network', wsEndpoint);
    url.searchParams.set('ip', ip);
    axios.get(url.toString(), { signal: controller.signal, timeout: 30000, withCredentials: false }).then((response) => {
      if (!cancelled) setData(response.data);
    }).catch((failure) => {
      if (!cancelled) setError(failure.response?.status === 404 ? 'Network data is unavailable. Update the Java service and refresh this view.' : failure.response?.data?.error || failure.message);
    }).finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; controller.abort(); };
  }, [ip, wsEndpoint, hasDeviceData, reload]);
  return <Box sx={{ p: 2, flex: 1, minHeight: 0, overflow: 'auto' }}>
    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, mb: 2 }}>
      <Typography sx={{ fontWeight: 600 }}>Network{ip ? ` · ${ip}` : ''}</Typography>
      <Button size="small" startIcon={<RefreshIcon />} disabled={!ip || loading} onClick={() => setReload((value) => value + 1)}>Refresh map</Button>
    </Box>
    {!ip ? <Typography color="text.secondary">Select an open session to view its network.</Typography>
      : loading ? <Box role="status" sx={{ display: 'flex', alignItems: 'center', gap: 1 }}><CircularProgress size={18} />Loading network map…</Box>
        : error ? <Typography color="error">{error}</Typography>
          : data?.available ? <NetworkMap key={ip} data={data} filter={filter} />
            : <Typography color="text.secondary">No saved hardware data. In Address Book, enable Read device data and click Read PLC to capture the network.</Typography>}
  </Box>;
}
