import { useMemo, useRef } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Typography from '@mui/material/Typography';
import DownloadIcon from '@mui/icons-material/Download';
import { layoutNetwork } from './programGraph';

const COLORS = { ON: '#128446', OFF: '#c23636', UNKNOWN: '#8993a3' };
const widthOf = (element) => (element.kind === 'OR' ? 0 : 18);
const symbolLines = (name) => {
  if (name.length < 28) return [name];
  const split = name.lastIndexOf('.', 30);
  return split > 0 ? [name.slice(0, split + 1), name.slice(split + 1)] : [name.slice(0, 27), name.slice(27)];
};

export default function LadderDiagram({ program, network, snapshot, onSelectCoil }) {
  const svgRef = useRef(null);
  const layout = useMemo(() => layoutNetwork(network), [network]);
  const elements = network.elements || {};
  const connections = Object.values(elements).flatMap((element) => element.outgoing || []);
  const point = (id) => layout.positions[id];
  const color = (id) => (!snapshot ? '#15212b' : snapshot.nodes[id] ? COLORS[snapshot.nodes[id].output] : '#cbd2da');
  const saveImage = () => {
    const xml = new XMLSerializer().serializeToString(svgRef.current);
    const url = URL.createObjectURL(new Blob([xml], { type: 'image/svg+xml;charset=utf-8' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = (program.name + '-network-' + network.position).replace(/[^a-zA-Z0-9._-]/g, '_') + '.svg';
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  const issues = [...(network.issues || []), ...layout.issues];
  return (
    <Box sx={{ border: '1px solid #344154', borderRadius: 1, mb: 2, overflow: 'hidden' }}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, px: 1.5, py: 0.5 }}>
        <Typography sx={{ fontWeight: 600, fontSize: 13 }}>
          Network {network.position}: {network.title}
        </Typography>
        <Button size="small" startIcon={<DownloadIcon />} onClick={saveImage}>
          Save SVG
        </Button>
      </Box>
      {issues.length > 0 && (
        <Typography color="warning.main" sx={{ px: 1.5, py: 1, fontSize: 12 }}>
          {issues.join(' · ')}
        </Typography>
      )}
      <Box sx={{ overflowX: 'auto', bgcolor: '#fff' }}>
        <svg
          ref={svgRef}
          xmlns="http://www.w3.org/2000/svg"
          viewBox={'0 0 ' + layout.width + ' ' + layout.height}
          role="img"
          aria-label={'Ladder network ' + network.position + ': ' + network.title}
          style={{ display: 'block', width: '100%', minWidth: 750, fontFamily: 'Arial, sans-serif' }}>
          <rect width={layout.width} height={layout.height} fill="white" />
          <text x="18" y="22" fill="#15212b" fontSize="13" fontWeight="bold">
            {program.name} · Network {network.position}: {network.title}
          </text>
          {snapshot && (
            <text x="18" y="42" fill="#5b6778" fontSize="11">
              Snapshot: {new Date(snapshot.capturedAt).toLocaleString()} · green: power ON · red: power OFF · gray: unknown
            </text>
          )}
          <line x1="44" x2="44" y1="65" y2={layout.height - 25} stroke={color('$power')} strokeWidth="2" />
          {connections.map((edge) => {
            const target = point(edge.toElementId);
            const source = point(edge.fromElementId);
            if (!target || (!source && edge.fromElementId !== '$power')) return null;
            const x1 = source ? source.x + widthOf(elements[edge.fromElementId]) : 44;
            const y1 = source ? source.y : target.y;
            const x2 = target.x - widthOf(elements[edge.toElementId]);
            const y2 = target.y;
            const merge = elements[edge.toElementId].kind === 'OR';
            const bend = merge ? x2 : x1 + Math.min(48, (x2 - x1) / 2);
            const path = y1 === y2 ? 'M ' + x1 + ' ' + y1 + ' H ' + x2 : 'M ' + x1 + ' ' + y1 + ' H ' + bend + ' V ' + y2 + ' H ' + x2;
            return (
              <path
                key={[edge.wireId, edge.fromElementId, edge.fromPin, edge.toElementId, edge.toPin].join(':')}
                d={path}
                fill="none"
                stroke={snapshot && !snapshot.nodes[edge.toElementId] ? '#cbd2da' : color(edge.fromElementId)}
                strokeWidth="2"
              />
            );
          })}
          {Object.entries(layout.positions).map(([id, position]) => {
            const element = elements[id];
            const symbol = program.symbols?.[element.operandRefs?.operand];
            const negated = element.negatedPins?.includes('operand');
            const isCoil = element.kind === 'COIL';
            const blocker = snapshot?.blockingContactIds.includes(id);
            const label = symbol?.name || (element.kind === 'OR' ? '' : element.gate);
            const stroke = color(id);
            return (
              <g
                key={id}
                transform={'translate(' + position.x + ',' + position.y + ')'}
                role={isCoil ? 'button' : undefined}
                tabIndex={isCoil ? 0 : undefined}
                aria-label={isCoil ? 'Explain coil ' + label : undefined}
                onClick={isCoil ? () => onSelectCoil(network, id) : undefined}
                onKeyDown={
                  isCoil
                    ? (event) => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          event.preventDefault();
                          onSelectCoil(network, id);
                        }
                      }
                    : undefined
                }
                style={{ cursor: isCoil ? 'pointer' : 'default' }}>
                <title>{(symbol?.address ? symbol.address + ' ' : '') + label + (isCoil ? ' — click to capture upstream values' : '')}</title>
                {isCoil && <rect x="-30" y="-65" width="60" height="85" fill="transparent" />}
                {blocker && <rect x="-30" y="-18" width="60" height="36" rx="5" fill="#ffe5e5" stroke="#c23636" />}
                {snapshot?.coilId === id && <rect x="-29" y="-19" width="58" height="38" rx="5" fill="#eef3ff" stroke="#497bcc" />}
                {element.kind === 'CONTACT' && (
                  <g stroke={stroke} strokeWidth="2" fill="none">
                    <path d="M -18 0 H -6 M 6 0 H 18 M -6 -11 V 11 M 6 -11 V 11" />
                    {negated && <path d="M -10 12 L 10 -12" />}
                  </g>
                )}
                {isCoil && (
                  <g stroke={stroke} strokeWidth="2" fill="none">
                    <path d="M -18 0 H -12 M 12 0 H 18 M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" />
                    {negated && <path d="M -10 12 L 10 -12" />}
                  </g>
                )}
                {element.kind === 'OR' && <circle r="3" fill={stroke} />}
                {element.kind === 'UNKNOWN' && (
                  <g>
                    <rect x="-18" y="-14" width="36" height="28" fill="#fff3d4" stroke="#b67b17" />
                    <text textAnchor="middle" y="4" fill="#80500b" fontSize="11">
                      ?
                    </text>
                  </g>
                )}
                {element.kind !== 'OR' && (
                  <g fontSize="12" textAnchor="middle" fill="#007e9b">
                    <text y="-52">{symbol?.address || ''}</text>
                    {symbolLines(label).map((line, index) => (
                      <text key={index} y={-36 + index * 14}>
                        {line}
                      </text>
                    ))}
                  </g>
                )}
                {snapshot?.nodes[id]?.operand && (
                  <text y="30" textAnchor="middle" fill="#5b6778" fontSize="10">
                    Value: {snapshot.nodes[id].operand.state}
                    {isCoil ? ' · expected: ' + snapshot.nodes[id].expectedValue : ''}
                  </text>
                )}
                {position.terminal && <line x1="18" x2="46" y1="0" y2="0" stroke={stroke} strokeWidth="2" />}
              </g>
            );
          })}
        </svg>
      </Box>
    </Box>
  );
}
