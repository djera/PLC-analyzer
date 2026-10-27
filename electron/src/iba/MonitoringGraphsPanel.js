import { memo, useEffect, useMemo, useState } from 'react';
import PropTypes from 'prop-types';
import { Box, IconButton, MenuItem, Paper, Select, SvgIcon, Switch, Tooltip as MuiTooltip, Typography } from '@mui/material';
import CloseIcon from '@mui/icons-material/Close';
import { GRAPH_SCROLL_MS } from './graphTiming';
import { getDisplayObjects } from './SortableGroupItems';
import { recordGraphTiming } from './graphDiagnostics';
import RefreshIcon from '@mui/icons-material/Refresh';
import PlayArrowIcon from '@mui/icons-material/PlayArrow';
import PauseIcon from '@mui/icons-material/Pause';
import ibaLogo from './assets/iba-logo.png';
import { enc } from './helpers';
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';

const ENABLE_IBA_DOWNLOAD = false;

const COLORS = [
  '#7FA6D9',
  '#E8929B',
  '#83B99A',
  '#B395D0',
  '#DCAF74',
  '#78BEC5',
  '#D793BA',
  '#AAB878',
  '#9298CC',
  '#DC9C7D',
  '#80B5AE',
  '#C2A0BE',
  '#B8AA79',
  '#8DB7D2',
  '#BF8E95',
  '#9FBE8D',
  '#A799BA',
  '#CDAD94',
  '#8EA9AB',
  '#C7A3D2'
];
const formatTime = (time) => new Date(time).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });
const rangeTimeFormatter = new Intl.DateTimeFormat('en-GB', {
  year: 'numeric',
  month: 'short',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  fractionalSecondDigits: 3,
  hour12: false,
  timeZoneName: 'short'
});
const formatSampleTime = (time) => `${formatTime(time)}.${String(new Date(time).getMilliseconds()).padStart(3, '0')}`;
const formatValue = (value) => (typeof value === 'number' ? Number(value.toFixed(3)).toString() : String(value ?? '—'));
const downloadSampleData = () => {
  const bytes = enc('2024-05-20T09:00:00', 0.2, {
    Temperature_C: [22.5, 22.6, 22.7, 22.6, 22.5],
    Pressure_kPa: [101.3, 101.4, 101.3, 101.2, 101.3],
    Flow_LPM: [5.0, 5.1, 5.0, 4.9, 5.0]
  });
  const now = new Date();
  const pad = (value) => String(value).padStart(2, '0');
  const stamp = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}-${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`;
  const url = URL.createObjectURL(new Blob([bytes], { type: 'application/octet-stream' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = `data-${stamp}.dat`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
};
const IPHONE_SWITCH_SX = {
  width: 44,
  height: 26,
  p: 0,
  '& .MuiSwitch-switchBase': {
    p: '2px',
    color: '#fff',
    transitionDuration: '200ms',
    '&.Mui-checked': {
      transform: 'translateX(18px)',
      color: '#fff',
      '& + .MuiSwitch-track': { bgcolor: '#34C759', opacity: 1 }
    },
    '&.Mui-focusVisible .MuiSwitch-thumb': { outline: '2px solid #8abaff', outlineOffset: '2px' }
  },
  '& .MuiSwitch-thumb': { width: 22, height: 22, boxShadow: '0 2px 4px rgba(0,0,0,0.25)' },
  '& .MuiSwitch-track': { borderRadius: '13px', bgcolor: '#636366', opacity: 1, transition: 'background-color 200ms' }
};

export function valueAtMarker(history, time, isBoolean) {
  if (!history.length || time < history[0].time || time > history[history.length - 1].time) return null;
  let low = 0;
  let high = history.length - 1;
  while (low < high) {
    const middle = Math.ceil((low + high) / 2);
    if (history[middle].time <= time) low = middle;
    else high = middle - 1;
  }
  const before = history[low];
  if (!Number.isFinite(before.value)) return null;
  if (before.time === time || isBoolean) return before.value;
  const after = history[low + 1];
  if (!after || !Number.isFinite(after.value)) return null;
  return before.value + ((time - before.time) / (after.time - before.time)) * (after.value - before.value);
}

export function zoomGraphDomain(graph, range) {
  let min = Infinity;
  let max = -Infinity;
  const include = (value) => {
    if (!Number.isFinite(value)) return;
    min = Math.min(min, value);
    max = Math.max(max, value);
  };
  graph.history.forEach((point) => {
    if (point.time >= range[0] && point.time <= range[1]) include(point.value);
  });
  range.forEach((time) => include(valueAtMarker(graph.history, time, graph.isBoolean)));
  if (!Number.isFinite(min)) return graph.yDomain;
  const padding = max === min ? Math.max(Math.abs(min) * 0.05, 0.1) : (max - min) * 0.05;
  return [min - padding, max + padding];
}

function SubgroupChart({ graphs, liveTime, limitHistory, timeDomain, onRemove, markers, onMarkerMove, windowMs, paused, onZoom }) {
  const sharedYDomain = useMemo(() => {
    const numericGraphs = graphs.filter((graph) => graph.graphable);
    if (!numericGraphs.length) return [0, 1];
    return numericGraphs.reduce(([min, max], graph) => [Math.min(min, graph.yDomain[0]), Math.max(max, graph.yDomain[1])], [Infinity, -Infinity]);
  }, [graphs]);
  const [drag, setDrag] = useState(null);
  const selectionBase = limitHistory ? liveTime - windowMs : timeDomain[0];
  const selectionSpan = limitHistory ? windowMs : timeDomain[1] - timeDomain[0];
  const selectedRange = drag ? [selectionBase + Math.min(drag.start, drag.end) * selectionSpan, selectionBase + Math.max(drag.start, drag.end) * selectionSpan] : null;
  const relativeTicks = useMemo(() => {
    const step = windowMs <= 10000 ? 1000 : windowMs === 30000 ? 5000 : 10000;
    return Array.from({ length: windowMs / step + 1 }, (_, index) => -windowMs + index * step);
  }, [windowMs]);
  const markerDeltas = useMemo(() => {
    if (!markers.some((marker) => marker.enabled)) return null;
    const start = limitHistory ? liveTime - windowMs : timeDomain[0];
    const span = limitHistory ? windowMs : timeDomain[1] - timeDomain[0];
    const times = markers.map((marker) => start + marker.position * span);
    return new Map(
      graphs.map((graph) => {
        const first = valueAtMarker(graph.history, times[0], graph.isBoolean);
        const second = valueAtMarker(graph.history, times[1], graph.isBoolean);
        return [graph.id, { first, second, delta: first === null || second === null ? null : second - first }];
      })
    );
  }, [graphs, markers, liveTime, limitHistory, timeDomain, windowMs]);
  const data = useMemo(() => {
    const points = new Map();
    graphs.forEach((graph) => {
      if (!graph.graphable) return;
      graph.history.forEach(({ time, value }) => {
        if (!points.has(time)) points.set(time, { time });
        points.get(time)[graph.id] = value;
      });
    });
    return [...points.values()].sort((a, b) => a.time - b.time);
  }, [graphs]);
  const chartData = useMemo(() => (limitHistory ? data.map((point) => ({ ...point, relativeTime: point.time - liveTime })) : data), [data, limitHistory, liveTime]);

  return (
    <Box sx={{ position: 'relative', flex: 1, minHeight: 0 }}>
      <Box sx={{ position: 'absolute', top: 8, left: 14, zIndex: 2, maxWidth: '65%', maxHeight: '35%', overflow: 'auto', bgcolor: 'rgba(26,34,46,0.92)' }}>
        {graphs.map((graph, index) => (
          <Box key={graph.id} sx={{ display: 'flex', alignItems: 'center', gap: 0.5, color: COLORS[index % COLORS.length], height: 18 }}>
            <Box sx={{ width: 12, borderTop: '1px solid', flexShrink: 0 }} />
            <MuiTooltip title={graph.path}>
              <Typography component="span" noWrap sx={{ font: '11px Tahoma, Arial, sans-serif' }}>
                [{formatValue(graph.latestValue)}] {graph.label || graph.path}
                {graph.graphable ? ` (${sharedYDomain.map(formatValue).join(' – ')})` : ''}
                {!graph.graphable ? ' (not numeric)' : ''}
                {markerDeltas && markers.every((marker) => marker.enabled) && <strong>{` · ΔY: ${formatValue(markerDeltas.get(graph.id).delta)}`}</strong>}
                {markerDeltas && markers[0].enabled && ` · M1: ${formatValue(markerDeltas.get(graph.id).first)}`}
                {markerDeltas && markers[1].enabled && ` · M2: ${formatValue(markerDeltas.get(graph.id).second)}`}
              </Typography>
            </MuiTooltip>
            <IconButton size="small" sx={{ p: 0, color: 'inherit', flexShrink: 0 }} onClick={() => onRemove(graph.id)} aria-label={`Remove signal ${graph.label || graph.path}`}>
              <CloseIcon sx={{ fontSize: 12 }} />
            </IconButton>
          </Box>
        ))}
      </Box>
      {paused && (
        <MuiTooltip
          open={Boolean(drag)}
          followCursor
          describeChild
          disableHoverListener
          disableFocusListener
          disableTouchListener
          disableInteractive
          placement="top-start"
          TransitionProps={{ timeout: 0 }}
          title={
            selectedRange ? (
              <Box sx={{ fontSize: 11, fontVariantNumeric: 'tabular-nums' }}>
                <div>From: {rangeTimeFormatter.format(selectedRange[0])}</div>
                <div>To: {rangeTimeFormatter.format(selectedRange[1])}</div>
                <div>Duration: {((selectedRange[1] - selectedRange[0]) / 1000).toFixed(3)} s</div>
              </Box>
            ) : (
              ''
            )
          }>
          <Box
            aria-label="Drag to zoom paused graph"
            onPointerDown={(event) => {
              if (event.button !== 0) return;
              event.preventDefault();
              event.currentTarget.setPointerCapture(event.pointerId);
              const bounds = event.currentTarget.getBoundingClientRect();
              const start = Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width));
              setDrag({ start, end: start });
            }}
            onPointerMove={(event) => {
              if (!event.currentTarget.hasPointerCapture(event.pointerId)) return;
              const bounds = event.currentTarget.getBoundingClientRect();
              const end = Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width));
              setDrag((current) => (current ? { ...current, end } : null));
            }}
            onPointerUp={(event) => {
              if (!event.currentTarget.hasPointerCapture(event.pointerId)) return;
              event.currentTarget.releasePointerCapture(event.pointerId);
              const bounds = event.currentTarget.getBoundingClientRect();
              const end = Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width));
              if (drag && Math.abs(end - drag.start) * bounds.width >= 5) {
                const startTime = limitHistory ? liveTime - windowMs : timeDomain[0];
                const span = limitHistory ? windowMs : timeDomain[1] - timeDomain[0];
                onZoom([startTime + Math.min(drag.start, end) * span, startTime + Math.max(drag.start, end) * span]);
              }
              setDrag(null);
            }}
            onPointerCancel={() => setDrag(null)}
            onLostPointerCapture={() => setDrag(null)}
            sx={{ position: 'absolute', left: 8, right: 6, top: 8, bottom: 30, zIndex: 1, cursor: 'crosshair', touchAction: 'none', userSelect: 'none' }}>
            {drag && (
              <Box
                sx={{
                  position: 'absolute',
                  top: 0,
                  bottom: 0,
                  left: Math.min(drag.start, drag.end) * 100 + '%',
                  width: Math.abs(drag.end - drag.start) * 100 + '%',
                  bgcolor: '#8abaff33',
                  border: '1px solid #8abaff',
                  pointerEvents: 'none'
                }}
              />
            )}
          </Box>
        </MuiTooltip>
      )}
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={chartData} margin={{ top: 8, right: 6, left: 8, bottom: 0 }}>
          <CartesianGrid stroke="#344154" />
          <XAxis
            dataKey={limitHistory ? 'relativeTime' : 'time'}
            type="number"
            ticks={limitHistory ? relativeTicks : undefined}
            interval={limitHistory ? 0 : 'preserveEnd'}
            domain={limitHistory ? [-windowMs, 0] : timeDomain}
            allowDataOverflow
            tickFormatter={limitHistory ? (time) => `${time / 1000}s` : formatTime}
            tick={{ fontSize: 10, fill: '#a4b2c5' }}
            axisLine={{ stroke: '#617189' }}
            minTickGap={45}
          />
          <YAxis yAxisId="subgroup" type="number" domain={sharedYDomain} allowDataOverflow hide />
          <Tooltip
            labelFormatter={(label, payload) => formatSampleTime(payload?.[0]?.payload?.time ?? (limitHistory ? liveTime + Number(label) : label))}
            formatter={formatValue}
            contentStyle={{ fontSize: 11, backgroundColor: '#202c3b', border: '1px solid #46566d', color: '#e1e8f2' }}
          />
          {graphs.map(
            (graph, index) =>
              graph.graphable && (
                <Line
                  key={graph.id}
                  type={graph.isBoolean ? 'stepAfter' : 'linear'}
                  dataKey={graph.id}
                  yAxisId="subgroup"
                  name={graph.label || graph.path}
                  stroke={COLORS[index % COLORS.length]}
                  strokeWidth={1.5}
                  connectNulls
                  dot={false}
                  activeDot={false}
                  isAnimationActive={false}
                />
              )
          )}
        </LineChart>
      </ResponsiveContainer>
      <Box sx={{ position: 'absolute', left: 8, right: 6, top: 8, bottom: 30, pointerEvents: 'none', zIndex: 3 }}>
        {markers.map(
          (marker, index) =>
            marker.enabled && (
              <Box
                key={index}
                role="slider"
                tabIndex={0}
                aria-label={'Marker ' + (index + 1)}
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={Math.round(marker.position * 100)}
                aria-valuetext={formatSampleTime((limitHistory ? liveTime - windowMs : timeDomain[0]) + marker.position * (limitHistory ? windowMs : timeDomain[1] - timeDomain[0]))}
                onPointerDown={(event) => {
                  if (event.button !== 0) return;
                  event.preventDefault();
                  event.currentTarget.focus();
                  event.currentTarget.setPointerCapture(event.pointerId);
                }}
                onPointerMove={(event) => {
                  if (!event.currentTarget.hasPointerCapture(event.pointerId)) return;
                  const bounds = event.currentTarget.parentElement.getBoundingClientRect();
                  if (bounds.width) onMarkerMove(index, Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width)));
                }}
                onPointerUp={(event) => {
                  if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
                }}
                onKeyDown={(event) => {
                  if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
                  event.preventDefault();
                  onMarkerMove(index, event.key === 'Home' ? 0 : event.key === 'End' ? 1 : Math.max(0, Math.min(1, marker.position + (event.key === 'ArrowLeft' ? -0.005 : 0.005))));
                }}
                sx={{
                  position: 'absolute',
                  left: marker.position * 100 + '%',
                  top: 0,
                  bottom: 0,
                  width: 14,
                  transform: 'translateX(-50%)',
                  cursor: 'ew-resize',
                  touchAction: 'none',
                  pointerEvents: 'auto',
                  color: index === 0 ? '#ffd166' : '#66d9ef',
                  '&::after': { content: '""', position: 'absolute', left: '50%', top: 0, bottom: 0, borderLeft: '1px dashed currentColor' },
                  '&:focus-visible': { outline: '1px solid currentColor' }
                }}>
                <Box component="span" sx={{ position: 'absolute', top: 0, left: 0, width: 14, textAlign: 'center', bgcolor: '#202c3b', fontSize: 11, zIndex: 1, userSelect: 'none' }}>
                  {index + 1}
                </Box>
              </Box>
            )
        )}
      </Box>
    </Box>
  );
}

function MonitoringGraphsPanel({ groups, graphs, onRemove, onRefresh, limitHistory, onLimitHistoryChange, windowMs, onWindowChange, recorded = false, recordedTimeDomain, onRecordedRangeChange }) {
  const [markers, setMarkers] = useState([
    { enabled: false, position: 0.33 },
    { enabled: false, position: 0.67 }
  ]);
  const moveMarker = (index, position) => setMarkers((current) => current.map((marker, i) => (i === index ? { ...marker, position } : marker)));
  const [liveTime, setLiveTime] = useState(Date.now);
  const [pausedSnapshot, setPausedSnapshot] = useState(null);
  const paused = recorded || pausedSnapshot !== null;
  const [zoomDomain, setZoomDomain] = useState(null);
  const displayWindowMs = pausedSnapshot?.windowMs ?? windowMs;
  const displayGroups = pausedSnapshot?.groups ?? groups;
  const displayGraphs = pausedSnapshot?.graphs ?? graphs;
  const displayTime = pausedSnapshot?.time ?? liveTime;
  const displayLimitHistory = !zoomDomain && (pausedSnapshot?.limitHistory ?? limitHistory);
  const togglePlayback = () => {
    setZoomDomain(null);
    if (paused) {
      setLiveTime(Date.now());
      setPausedSnapshot(null);
    } else {
      setPausedSnapshot({ groups, graphs, time: liveTime, limitHistory, windowMs });
    }
  };
  useEffect(() => {
    if (!limitHistory || paused) return undefined;
    const startTime = Date.now();
    const startFrame = performance.now();
    let lastFrame = startFrame;
    let previousFrame = startFrame;
    let frame;
    setLiveTime(startTime);
    const advance = (now) => {
      recordGraphTiming('animationFrameInterval', now - previousFrame);
      previousFrame = now;
      if (now - lastFrame >= GRAPH_SCROLL_MS) {
        recordGraphTiming('viewportClockOffset', startTime + now - startFrame - Date.now());
        setLiveTime(startTime + now - startFrame);
        lastFrame = now - ((now - lastFrame) % GRAPH_SCROLL_MS);
      }
      frame = requestAnimationFrame(advance);
    };
    frame = requestAnimationFrame(advance);
    return () => cancelAnimationFrame(frame);
  }, [limitHistory, paused]);

  useEffect(() => {
    if (paused) return;
    const now = Date.now();
    graphs.forEach((graph) => {
      const latest = graph.history[graph.history.length - 1];
      if (latest) recordGraphTiming(`latestSampleAgeAtCommit:${graph.keyPath[0]}`, now - latest.time);
    });
  }, [graphs, liveTime, paused]);

  const sections = useMemo(
    () =>
      displayGroups
        .filter((group) => group.expanded && groups.some((current) => current.id === group.id && current.expanded))
        .flatMap((group) =>
          (group.subgroups || []).map((subgroup) => {
            const items = getDisplayObjects(group).filter((item) => item.subgroupId === subgroup.id);
            return {
              id: JSON.stringify([group.id, subgroup.id]),
              label: group.ip + ' — ' + subgroup.label,
              graphs: items.map((item) => displayGraphs.find((graph) => graph.groupId === group.id && graph.objectPathKey === item.pathKey)).filter(Boolean)
            };
          })
        ),
    [displayGroups, displayGraphs, groups]
  );
  const fullTimeDomain = useMemo(() => {
    let min = Infinity;
    let max = -Infinity;
    displayGraphs.forEach((graph) =>
      graph.history.forEach(({ time }) => {
        min = Math.min(min, time);
        max = Math.max(max, time);
      })
    );
    return Number.isFinite(min) ? [min, max === min ? min + 1 : max] : [0, 1];
  }, [displayGraphs]);

  const timeDomain = recordedTimeDomain ?? zoomDomain ?? fullTimeDomain;
  const zoom = (domain) => {
    setZoomDomain(domain);
    if (recorded) onRecordedRangeChange?.(domain);
  };
  const visibleRange = displayLimitHistory ? [displayTime - displayWindowMs, displayTime] : timeDomain;

  return (
    <Paper variant="outlined" sx={{ height: '100%', minHeight: 0, minWidth: 0, position: 'relative', bgcolor: '#1a222e', overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1, px: 1, py: 0.75, flexShrink: 0 }}>
        <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 1 }}>
          {markers.map((marker, index) => (
            <Box component="label" key={index} sx={{ display: 'flex', alignItems: 'center', gap: 0.5, mb: 0, fontSize: 11, color: 'text.secondary', cursor: 'pointer' }}>
              Marker {index + 1}
              <Switch
                checked={marker.enabled}
                onChange={(event) => {
                  const enabled = event.target.checked;
                  setMarkers((current) => current.map((entry, i) => (i === index ? { ...entry, enabled } : entry)));
                }}
                inputProps={{ 'aria-label': 'Enable marker ' + (index + 1) }}
                sx={IPHONE_SWITCH_SX}
              />
            </Box>
          ))}
          {ENABLE_IBA_DOWNLOAD && paused && (
            <MuiTooltip title="Download sample iba data">
              <IconButton onClick={downloadSampleData} aria-label="Download sample iba data" size="small" sx={{ width: 26, height: 26, p: 0, borderRadius: 1, overflow: 'hidden' }}>
                <Box component="img" src={ibaLogo} alt="iba" sx={{ width: 26, height: 26, display: 'block', clipPath: 'inset(0 round 22%)' }} />
              </IconButton>
            </MuiTooltip>
          )}
          {markers.every((marker) => marker.enabled) && (
            <Typography sx={{ font: '11px monospace', color: 'text.primary' }}>
              <strong>Δt: {((Math.abs(markers[1].position - markers[0].position) * (displayLimitHistory ? displayWindowMs : timeDomain[1] - timeDomain[0])) / 1000).toFixed(3)} s</strong>
              {markers
                .map(
                  (marker, index) =>
                    ` · M${index + 1}: ${formatSampleTime(
                      (displayLimitHistory ? displayTime - displayWindowMs : timeDomain[0]) + marker.position * (displayLimitHistory ? displayWindowMs : timeDomain[1] - timeDomain[0])
                    )}`
                )
                .join('')}
            </Typography>
          )}
        </Box>
        <Box sx={{ ml: 'auto', display: 'flex', alignItems: 'center', gap: 1 }}>
          {limitHistory && (
            <Typography component="span" sx={{ font: '11px monospace', color: 'text.secondary' }}>
              {formatSampleTime(displayTime)}
            </Typography>
          )}
          {onRefresh && (
            <MuiTooltip title="Restore all signals from the selected group">
              <IconButton size="small" onClick={onRefresh} aria-label="Restore all group signals" sx={{ width: 44, height: 26, p: 0, bgcolor: 'transparent', '&:hover': { bgcolor: 'transparent' } }}>
                <RefreshIcon sx={{ fontSize: 26 }} />
              </IconButton>
            </MuiTooltip>
          )}
          {!recorded && (
            <Select
              disabled={paused}
              size="small"
              value={windowMs}
              onChange={(event) => onWindowChange(Number(event.target.value))}
              inputProps={{ 'aria-label': 'Graph time window' }}
              sx={{ height: 26, fontSize: 11, '& .MuiSelect-select': { py: 0.25, pl: 1 } }}>
              {[5, 10, 30, 60].map((seconds) => (
                <MenuItem key={seconds} value={seconds * 1000}>
                  {seconds}s
                </MenuItem>
              ))}
            </Select>
          )}
          {paused && zoomDomain && (
            <MuiTooltip title="Reset zoom">
              <IconButton aria-label="Reset graph zoom" onClick={() => zoom(null)} size="small">
                <SvgIcon viewBox="0 0 24 24">
                  <circle cx="10" cy="10" r="7" fill="none" stroke="currentColor" strokeWidth="1.8" />
                  <path d="M15 15l6 6M7.5 7.5l5 5M12.5 7.5l-5 5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
                </SvgIcon>
              </IconButton>
            </MuiTooltip>
          )}
          {!recorded && (
            <MuiTooltip title={paused ? 'Resume graphing' : 'Pause graphs for analysis'}>
              <IconButton
                onClick={togglePlayback}
                aria-label={paused ? 'Play graphs' : 'Pause graphs'}
                sx={{ width: 26, height: 26, p: 0, color: paused ? '#34C759' : '#ff453a', bgcolor: 'transparent' }}>
                {paused ? <PlayArrowIcon sx={{ fontSize: 26 }} /> : <PauseIcon sx={{ fontSize: 26 }} />}
              </IconButton>
            </MuiTooltip>
          )}
          {!recorded && (
            <MuiTooltip title={limitHistory ? `Following the last ${windowMs / 1000} seconds` : `Showing buffered samples — maximum ${windowMs / 1000} seconds`}>
              <Switch checked={limitHistory} onChange={(event) => onLimitHistoryChange(event.target.checked)} inputProps={{ 'aria-label': 'Follow live time window' }} sx={IPHONE_SWITCH_SX} />
            </MuiTooltip>
          )}
        </Box>
      </Box>
      {(recordedTimeDomain || displayGraphs.length > 0) && (
        <Box
          aria-label="Visible graph time range"
          sx={{
            display: 'flex',
            flexWrap: 'wrap',
            gap: '2px 16px',
            px: 1.5,
            py: 0.5,
            borderTop: '1px solid #344154',
            color: 'text.secondary',
            fontSize: 11,
            fontVariantNumeric: 'tabular-nums',
            '& > span': { flex: '0 0 270px', maxWidth: '100%' }
          }}>
          <span>From: {rangeTimeFormatter.format(visibleRange[0])}</span>
          <span>To: {rangeTimeFormatter.format(visibleRange[1])}</span>
        </Box>
      )}
      <Box sx={{ flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflowY: 'auto' }}>
        {sections.length ? (
          sections.map((section) => (
            <Box key={section.id} sx={{ flex: '1 0 160px', minHeight: 160, display: 'flex', flexDirection: 'column', borderTop: '1px solid #344154' }}>
              <Typography sx={{ px: 1.5, fontSize: 11, color: 'text.secondary' }}>{section.label}</Typography>
              <SubgroupChart
                graphs={zoomDomain && !recorded ? section.graphs.map((graph) => ({ ...graph, yDomain: zoomGraphDomain(graph, zoomDomain) })) : section.graphs}
                paused={paused}
                onZoom={zoom}
                liveTime={displayTime}
                limitHistory={displayLimitHistory}
                windowMs={displayWindowMs}
                timeDomain={timeDomain}
                onRemove={onRemove}
                markers={markers}
                onMarkerMove={moveMarker}
              />
            </Box>
          ))
        ) : (
          <Box sx={{ m: 'auto', px: 2, color: 'text.secondary', fontSize: 12 }}>
            {recorded ? 'All signals are hidden. Restore signals to show them again.' : 'Drag signals into a subgroup to graph them.'}
          </Box>
        )}
      </Box>
    </Paper>
  );
}

MonitoringGraphsPanel.propTypes = {
  recorded: PropTypes.bool,
  recordedTimeDomain: PropTypes.arrayOf(PropTypes.number),
  onRecordedRangeChange: PropTypes.func,
  groups: PropTypes.array.isRequired,
  graphs: PropTypes.arrayOf(
    PropTypes.shape({
      id: PropTypes.string.isRequired,
      path: PropTypes.string.isRequired,
      label: PropTypes.string,
      latestValue: PropTypes.any,
      graphable: PropTypes.bool.isRequired,
      isBoolean: PropTypes.bool,
      yDomain: PropTypes.arrayOf(PropTypes.number).isRequired,
      history: PropTypes.arrayOf(PropTypes.object).isRequired
    })
  ).isRequired,
  onRemove: PropTypes.func.isRequired,
  limitHistory: PropTypes.bool.isRequired,
  windowMs: PropTypes.number.isRequired,
  onWindowChange: PropTypes.func,

  onLimitHistoryChange: PropTypes.func,
  onRefresh: PropTypes.func
};

export default memo(MonitoringGraphsPanel);
