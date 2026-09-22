import { useMemo, useState } from 'react';
import PropTypes from 'prop-types';
import Box from '@mui/material/Box';
import MonitoringGraphsPanel from './MonitoringGraphsPanel';

export default function RecordedMonitoringGraphs({ session, signals, loading, error }) {
  const [hiddenIds, setHiddenIds] = useState([]);
  const graphs = useMemo(
    () =>
      signals.map((signal) => {
        const history = (signal.rawData ?? [])
          .map((sample) => ({ time: sample.timestamp, timestampNs: sample.timestampNs, value: typeof sample.value === 'boolean' ? Number(sample.value) : sample.value }))
          .filter((point) => Number.isFinite(point.time) && Number.isFinite(point.value))
          .sort((a, b) => a.time - b.time);
        const label = signal.definition?.name || signal.memAddress || signal.identifier;
        return {
          id: signal.identifier,
          groupId: session?.recordingId,
          objectPathKey: signal.identifier,
          path: signal.definition?.offset || signal.memAddress || signal.identifier,
          label,
          latestValue: history[history.length - 1]?.value ?? null,
          graphable: history.length > 0 && Number.isFinite(signal.minValue) && Number.isFinite(signal.maxValue),
          isBoolean: signal.definition?.type === 'BOOL',
          yDomain: [signal.minValue, signal.maxValue],
          history
        };
      }),
    [signals, session?.recordingId]
  );
  const visibleGraphs = graphs.filter((graph) => !hiddenIds.includes(graph.id));
  const groups = session
    ? [
        {
          id: session.recordingId,
          ip: session.ip,
          expanded: true,
          objects: visibleGraphs.map((graph) => ({ pathKey: graph.id, subgroupId: graph.id })),
          subgroups: visibleGraphs.map((graph) => ({ id: graph.id, label: graph.label }))
        }
      ]
    : [];

  if (!session || loading || error || !graphs.some((graph) => graph.graphable)) {
    return (
      <Box role="status" sx={{ m: 'auto', p: 2, color: 'text.secondary' }}>
        {!session ? 'Select a recorded session to view its graphs.' : loading ? 'Loading recorded samples…' : error || 'No graphable samples in this recording.'}
      </Box>
    );
  }

  return (
    <MonitoringGraphsPanel
      recorded
      groups={groups}
      graphs={visibleGraphs}
      limitHistory={false}
      windowMs={10000}
      onRemove={(id) => setHiddenIds((current) => [...current, id])}
      onRefresh={() => setHiddenIds([])}
    />
  );
}

RecordedMonitoringGraphs.propTypes = {
  session: PropTypes.shape({ recordingId: PropTypes.string.isRequired, ip: PropTypes.string.isRequired }),
  signals: PropTypes.array.isRequired,
  loading: PropTypes.bool.isRequired,
  error: PropTypes.string.isRequired
};
