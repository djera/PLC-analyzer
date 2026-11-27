import { useMemo, useRef } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Typography from '@mui/material/Typography';
import DownloadIcon from '@mui/icons-material/Download';
import { layoutNetwork } from './programGraph';
import LadderSvg from './LadderSvg';

export default function LadderDiagram({ program, network, snapshot, onSelectCoil, onSelectTimer, onSelectCall, onSelectWriter }) {
  const svgRef = useRef(null);
  const layout = useMemo(() => layoutNetwork(network), [network]);
  const saveImage = () => {
    const xml = new XMLSerializer().serializeToString(svgRef.current.querySelector('svg'));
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
          {network.inputProjection ? `Incoming #${network.inputProjection.parameter} - ${network.inputProjection.callerBlockType}${network.inputProjection.callerBlockNumber} - Network ${network.inputProjection.callerNetworkPosition}` : `Network ${network.position}: ${network.title || ''}`}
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
        <LadderSvg program={program} network={network} snapshot={snapshot} onSelectCoil={onSelectCoil} onSelectTimer={onSelectTimer} onSelectCall={onSelectCall} onSelectWriter={onSelectWriter} svgRef={svgRef} />
      </Box>
    </Box>
  );
}
