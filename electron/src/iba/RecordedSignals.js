import PropTypes from 'prop-types';
import Box from '@mui/material/Box';
import Paper from '@mui/material/Paper';
import Typography from '@mui/material/Typography';

export default function RecordedSignals({ session, signals, loading, error }) {
  const recordingId = session?.recordingId;
  return (
    <Paper variant="outlined" sx={{ minHeight: 0, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
      <Typography variant="subtitle1" sx={{ px: 2, py: 1.5, fontWeight: 600, borderBottom: '1px solid #344154', flexShrink: 0 }}>
        Signals
      </Typography>
      <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto', py: 0.5 }}>
        {!recordingId || loading || error || !signals.length ? (
          <Typography role="status" sx={{ p: 2, fontSize: 12, color: 'text.secondary' }}>
            {!recordingId ? 'Select a recorded session to view its signals.' : loading ? 'Loading signals…' : error || 'No signals in this recording.'}
          </Typography>
        ) : (
          signals.map((signal, index) => (
            <Box key={index} sx={{ px: 1.5, py: 0.5, minWidth: 0, '&:hover': { bgcolor: '#26364a' } }}>
              {signal !== null && typeof signal === 'object' ? (
                Object.entries(signal)
                  .filter(([key]) => key !== 'definition' && key !== 'rawData')
                  .map(([key, value]) => (
                    <Typography
                      key={key}
                      title={`${key}: ${typeof value === 'object' ? JSON.stringify(value) : value}`}
                      sx={{ font: '11px Tahoma, Arial, sans-serif', color: key === 'name' ? 'text.primary' : 'text.secondary' }}>
                      {key}: {typeof value === 'object' ? JSON.stringify(value) : String(value)}
                    </Typography>
                  ))
              ) : (
                <Typography sx={{ font: '12px Tahoma, Arial, sans-serif' }}>{String(signal)}</Typography>
              )}
            </Box>
          ))
        )}
      </Box>
    </Paper>
  );
}

RecordedSignals.propTypes = {
  session: PropTypes.shape({ recordingId: PropTypes.string.isRequired }),
  signals: PropTypes.array.isRequired,
  loading: PropTypes.bool.isRequired,
  error: PropTypes.string.isRequired
};
