import { useEffect, useMemo, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import { Box, Button, Typography } from '@mui/material';
import MonitoringGraphsPanel from './MonitoringGraphsPanel';
import useRecordedSignalData from './useRecordedSignalData';

const SIGNALS_PER_PAGE = 4;

export default function RecordedMonitoringGraphs({ session, signals, loading, error, wsEndpoint }) {
  const [hiddenIds, setHiddenIds] = useState([]);
  const [page, setPage] = useState(0);
  const [zoomRange, setZoomRange] = useState(null);
  const [maxPoints, setMaxPoints] = useState(1200);
  const [refresh, setRefresh] = useState(0);
  const container = useRef(null);
  const fullRange = useMemo(() => {
    if (!session) return null;
    const start = session.startedAt;
    return [start, Math.max(start + 1, (session.endedAt ?? Date.now()) + 1)];
  }, [session, refresh]);
  const range = zoomRange ?? fullRange;
  const availableSignals = useMemo(() => signals.filter((signal) => signal.minValue != null && signal.maxValue != null && !hiddenIds.includes(signal.identifier)), [signals, hiddenIds]);
  const pages = Math.max(1, Math.ceil(availableSignals.length / SIGNALS_PER_PAGE));
  const currentPage = Math.min(page, pages - 1);
  const pageSignals = useMemo(() => availableSignals.slice(currentPage * SIGNALS_PER_PAGE, (currentPage + 1) * SIGNALS_PER_PAGE), [availableSignals, currentPage]);
  const readings = useRecordedSignalData(session?.recordingId, pageSignals, range, maxPoints, wsEndpoint, refresh);
  useEffect(() => {
    const node = container.current;
    if (!node) return undefined;
    const observer = new ResizeObserver(([entry]) => {
      setMaxPoints(Math.max(200, Math.min(2000, Math.round(entry.contentRect.width * 2))));
    });
    observer.observe(node);
    return () => observer.disconnect();
  }, []);
  const graphs = useMemo(
    () =>
      pageSignals.map((signal) => {
        const data = readings.data.find((entry) => entry.memAddress === signal.memAddress);
        const history = (data?.points ?? [])
          .map((sample) => ({ time: sample.timestamp, timestampNs: sample.timestampNs, value: sample.value == null ? NaN : Number(sample.value) }))
          .filter((point) => Number.isFinite(point.time) && Number.isFinite(point.value));
        return {
          id: signal.identifier,
          groupId: session?.recordingId,
          objectPathKey: signal.identifier,
          path: signal.definition?.offset || signal.memAddress || signal.identifier,
          label: signal.definition?.name || signal.memAddress || signal.identifier,
          latestValue: history[history.length - 1]?.value ?? null,
          graphable: Number.isFinite(Number(signal.minValue)) && Number.isFinite(Number(signal.maxValue)),
          isBoolean: signal.definition?.type === 'BOOL',
          yDomain: [Number(signal.minValue), Number(signal.maxValue)],
          history
        };
      }),
    [pageSignals, readings.data, session?.recordingId]
  );
  const groups = session
    ? [
        {
          id: session.recordingId,
          ip: session.ip,
          expanded: true,
          objects: graphs.map((graph) => ({ pathKey: graph.id, subgroupId: graph.id })),
          subgroups: graphs.map((graph) => ({ id: graph.id, label: graph.label }))
        }
      ]
    : [];
  const resolutions = [...new Set(readings.data.map((entry) => entry.resolutionMs))];
  const resolutionText = resolutions.map((ms) => (ms === 0 ? 'Raw samples' : ms < 60000 ? `${ms} ms summaries` : `${ms / 60000} min summaries`)).join(' / ');
  const status = !session
    ? 'Select a recorded session to view its graphs.'
    : loading
    ? 'Loading recorded signals…'
    : error ||
      readings.error ||
      (readings.data.some((entry) => entry.pending) ? 'Preparing recording summaries…' : readings.loading ? 'Loading recorded samples…' : resolutionText || 'No numeric signals selected.');
  return (
    <Box ref={container} sx={{ display: 'flex', flexDirection: 'column', flex: 1, height: '100%', minHeight: 0, minWidth: 0 }}>
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, px: 1, py: 0.5 }}>
        <Typography role="status" sx={{ fontSize: 12, flex: 1, color: 'text.secondary' }}>
          {status}
        </Typography>
        {pages > 1 && (
          <>
            <Button size="small" disabled={currentPage === 0} onClick={() => setPage(currentPage - 1)}>
              Previous signals
            </Button>
            <Typography sx={{ fontSize: 12 }}>
              {currentPage + 1} / {pages}
            </Typography>
            <Button size="small" disabled={currentPage === pages - 1} onClick={() => setPage(currentPage + 1)}>
              Next signals
            </Button>
          </>
        )}
      </Box>
      {session && !loading && !error && (
        <Box sx={{ flex: 1, minHeight: 0 }}>
          <MonitoringGraphsPanel
            key={refresh}
            recorded
            groups={groups}
            graphs={graphs}
            limitHistory={false}
            windowMs={10000}
            recordedTimeDomain={range}
            onRecordedRangeChange={setZoomRange}
            onRemove={(id) => setHiddenIds((current) => [...current, id])}
            onRefresh={() => {
              setHiddenIds([]);
              setPage(0);
              setZoomRange(null);
              setRefresh((value) => value + 1);
            }}
          />
        </Box>
      )}
    </Box>
  );
}

RecordedMonitoringGraphs.propTypes = {
  session: PropTypes.shape({ recordingId: PropTypes.string.isRequired, ip: PropTypes.string.isRequired, startedAt: PropTypes.number.isRequired, endedAt: PropTypes.number }),
  signals: PropTypes.array.isRequired,
  loading: PropTypes.bool.isRequired,
  error: PropTypes.string.isRequired,
  wsEndpoint: PropTypes.string.isRequired
};
