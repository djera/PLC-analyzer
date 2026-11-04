import { useMemo } from 'react';
import { captureSnapshot, renderSvg } from './ladder.generated';

export default function LadderSvg({ program, network, snapshot, onSelectCoil = () => {}, svgRef }) {
  const markup = useMemo(() => {
    const states = snapshot || captureSnapshot(program, network, Object.keys(network.elements || {}), {}, false, Date.now());
    return renderSvg(program, network, states);
  }, [program, network, snapshot]);
  const select = event => {
    const element = event.target.closest('[data-element-id]');
    const id = element?.getAttribute('data-element-id');
    if (network.elements?.[id]?.kind === 'COIL') onSelectCoil(network, id);
  };
  return <div ref={svgRef} dangerouslySetInnerHTML={{ __html: markup }} onClick={select}
    onKeyDown={event => {
      if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); select(event); }
    }} />;
}
