import { useEffect } from 'react';
import Box from '@mui/material/Box';
import IconButton from '@mui/material/IconButton';
import Paper from '@mui/material/Paper';
import Typography from '@mui/material/Typography';
import RefreshIcon from '@mui/icons-material/Refresh';

export default function FuSavedSnapshots({ sendMessage, connected, history, selectedSnapshotId }) {
  useEffect(() => { if (connected) sendMessage({}, 'iba-fu-list'); }, [connected, selectedSnapshotId, sendMessage]);
  const snapshots = history?.items || [];
  return (
    <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ px: 2, py: 1.5, display: 'flex', alignItems: 'center', borderBottom: '1px solid #344154' }}>
        <Typography variant="subtitle1" sx={{ flex: 1, fontWeight: 600 }}>Saved FU snapshots</Typography>
        <IconButton size="small" disabled={!connected} onClick={() => sendMessage({}, 'iba-fu-list')}
          aria-label="Refresh saved FU snapshots" sx={{ width: 28, height: 28, flexShrink: 0 }}>
          <RefreshIcon sx={{ fontSize: 14 }} />
        </IconButton>
      </Box>
      <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto', py: 0.5 }}>
        {history?.error || !snapshots.length ? (
          <Typography role="status" sx={{ p: 2, fontSize: 12, color: 'text.secondary' }}>
            {history?.error || (connected ? 'No saved FU snapshots.' : 'Connect to load saved FU snapshots.')}
          </Typography>
        ) : snapshots.map((snapshot) => (
          <Box key={snapshot.snapshotId} component="button" type="button" disabled={!connected}
            onClick={() => sendMessage({ snapshotId: snapshot.snapshotId }, 'iba-fu-open')}
            aria-pressed={selectedSnapshotId === snapshot.snapshotId}
            sx={{ display: 'block', width: '100%', border: 0, textAlign: 'left', cursor: 'pointer', px: 1.5, py: 0.5,
              minWidth: 0, color: 'text.primary', bgcolor: selectedSnapshotId === snapshot.snapshotId ? '#304b6b' : 'transparent',
              '&:hover': { bgcolor: '#26364a' }, '&:focus-visible': { outline: '1px solid #8abaff', outlineOffset: -1 } }}>
            <Typography sx={{ fontSize: 13, fontWeight: 600 }}>{snapshot.ip} · {snapshot.ok ? 'Read' : 'Failed'}</Typography>
            <Typography sx={{ font: '11px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>{snapshot.profile}</Typography>
            <Typography sx={{ font: '11px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>{new Date(snapshot.savedAt).toLocaleString()}</Typography>
          </Box>
        ))}
      </Box>
    </Paper>
  );
}
