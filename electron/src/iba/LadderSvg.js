import { useMemo } from 'react';
import { captureSnapshot, renderSvg, s5Timer, packedTimer } from './ladder.generated';

export default function LadderSvg({ program, network, snapshot, onSelectCoil = () => {}, onSelectTimer = () => {}, onSelectCall = () => {}, onSelectWriter = () => {}, svgRef }) {
  const markup = useMemo(() => {
    const states = snapshot || captureSnapshot(program, network, Object.keys(network.elements || {}), {}, false, Date.now());
    return renderSvg(program, network, states);
  }, [program, network, snapshot]);
  const select = event => {
    const element = event.target.closest('[data-element-id]');
    const id = element?.getAttribute('data-element-id');
    if (element?.hasAttribute('data-timer-contact')) { onSelectTimer(network, id); return; }
    if (element?.hasAttribute('data-writer-network')) { onSelectWriter(element.getAttribute('data-writer-network'), element.getAttribute('data-writer-element')); return; }
    if (network.elements?.[id]?.kind === 'CALL') { onSelectCall(network, id); return; }
    if (network.elements?.[id]?.kind === 'COIL' || s5Timer(network.elements?.[id] || {}) || packedTimer(network.elements?.[id] || {})) onSelectCoil(network, id);
  };
  return <div ref={svgRef} dangerouslySetInnerHTML={{ __html: markup }} onClick={select}
    onKeyDown={event => {
      if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); select(event); }
    }} />;
}
