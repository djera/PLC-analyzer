import { useEffect, useState } from 'react';
import axios from 'axios';
import PropTypes from 'prop-types';
import Box from '@mui/material/Box';
import IconButton from '@mui/material/IconButton';
import Paper from '@mui/material/Paper';
import Typography from '@mui/material/Typography';
import RefreshIcon from '@mui/icons-material/Refresh';
import { getIbaApiUrl } from './ibaApi';

export default function RecordedSessions({ wsEndpoint, selectedRecordingId, onSelectSession }) {
  const [sessions, setSessions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError('');
    const url = getIbaApiUrl('getSessionList', wsEndpoint);
    axios
      .get(url.toString(), { withCredentials: false })
      .then(({ data }) => {
        if (!Array.isArray(data)) throw new Error('Invalid session list');
        if (!cancelled) setSessions(data);
      })
      .catch(() => {
        if (!cancelled) setError('Unable to load recorded sessions. Try refreshing.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [refresh, wsEndpoint]);

  return (
    <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ px: 2, py: 1.5, display: 'flex', alignItems: 'center', borderBottom: '1px solid #344154' }}>
        <Typography variant="subtitle1" sx={{ flex: 1, fontWeight: 600 }}>
          Recorded sessions
        </Typography>
        <IconButton size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)} aria-label="Refresh recorded sessions" sx={{ width: 28, height: 28, flexShrink: 0 }}>
          <RefreshIcon sx={{ fontSize: 14 }} />
        </IconButton>
      </Box>
      <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto', py: 0.5 }}>
        {loading || error || !sessions.length ? (
          <Typography role="status" sx={{ p: 2, fontSize: 12, color: 'text.secondary' }}>
            {loading ? 'Loading recorded sessions…' : error || 'No recorded sessions.'}
          </Typography>
        ) : (
          sessions.map((session) => (
            <Box
              key={session.recordingId}
              component="button"
              type="button"
              onClick={() => onSelectSession(session)}
              aria-pressed={selectedRecordingId === session.recordingId}
              sx={{
                display: 'block',
                width: '100%',
                border: 0,
                textAlign: 'left',
                cursor: 'pointer',
                px: 1.5,
                py: 0.5,
                minWidth: 0,
                color: 'text.primary',
                bgcolor: selectedRecordingId === session.recordingId ? '#304b6b' : 'transparent',
                '&:hover': { bgcolor: '#26364a' },
                '&:focus-visible': { outline: '1px solid #8abaff', outlineOffset: -1 }
              }}>
              <Typography sx={{ font: '12px Tahoma, Arial, sans-serif', fontWeight: 700 }}>{session.ip}</Typography>
              <Typography title={session.recordingId} sx={{ font: '10px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>
                {session.recordingId}
              </Typography>
              <Typography sx={{ font: '11px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>Started: {new Date(session.startedAt).toLocaleString()}</Typography>
              <Typography sx={{ font: '11px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>Ended: {session.endedAt === null ? '—' : new Date(session.endedAt).toLocaleString()}</Typography>
              <Typography sx={{ font: '11px Tahoma, Arial, sans-serif', color: 'text.secondary' }}>Samples: {session.sampleCount}</Typography>
            </Box>
          ))
        )}
      </Box>
    </Paper>
  );
}

RecordedSessions.propTypes = {
  wsEndpoint: PropTypes.string.isRequired,
  selectedRecordingId: PropTypes.string,
  onSelectSession: PropTypes.func.isRequired
};
