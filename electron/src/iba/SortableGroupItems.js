import { useEffect, useState } from 'react';
import Box from '@mui/material/Box';
import DragIndicatorIcon from '@mui/icons-material/DragIndicator';
import { FastReadingContext } from './ReadingField';

export function withDefaultSubgroup(group) {
  const subgroups = group.subgroups || [];
  const objects = group.objects.map((item) => (Object.prototype.hasOwnProperty.call(item, 'subgroupId') ? item : { ...item, subgroupId: 'subgroup-1' }));
  return {
    ...group,
    subgroups:
      !objects.some((item) => item.subgroupId === 'subgroup-1') || subgroups.some((subgroup) => subgroup.id === 'subgroup-1') ? subgroups : [{ id: 'subgroup-1', label: 'Subgroup 1' }, ...subgroups],
    nextSubgroupId: Math.max(2, group.nextSubgroupId || 1),
    objects
  };
}

export function reorderGroupItems(items, pathKey, destinationIndex) {
  const sourceIndex = items.findIndex((item) => item.pathKey === pathKey);
  if (sourceIndex < 0 || destinationIndex < 0 || destinationIndex >= items.length || sourceIndex === destinationIndex) return items;
  const reordered = [...items];
  const [item] = reordered.splice(sourceIndex, 1);
  reordered.splice(destinationIndex, 0, item);
  return reordered;
}

export function getDisplayObjects(group) {
  const remaining = new Map(group.objects.map((item) => [item.pathKey, item]));
  const ordered = [];
  (group.displayOrder || []).forEach((pathKey) => {
    if (!remaining.has(pathKey)) return;
    ordered.push(remaining.get(pathKey));
    remaining.delete(pathKey);
  });
  return [...ordered, ...remaining.values()];
}

export function moveGroupItem(group, pathKey, destinationId, destinationIndex) {
  const item = group.objects.find((entry) => entry.pathKey === pathKey);
  if (!item) return group;
  const subgroups = [...(group.subgroups || [])];
  let subgroupId = destinationId === 'main' ? null : destinationId;
  if (destinationId === 'new') {
    subgroupId = 'subgroup-' + (group.nextSubgroupId || 1);
    subgroups.push({ id: subgroupId, label: 'Subgroup ' + (group.nextSubgroupId || 1) });
  } else if (subgroupId && !subgroups.some((section) => section.id === subgroupId)) return group;
  const objects = getDisplayObjects(group).filter((entry) => entry.pathKey !== pathKey);
  const siblings = objects.filter((entry) => entry.subgroupId === subgroupId);
  const target = siblings[Math.max(0, destinationIndex)];
  const insertionIndex = target ? objects.indexOf(target) : siblings.length ? objects.indexOf(siblings[siblings.length - 1]) + 1 : objects.length;
  objects.splice(insertionIndex, 0, { ...item, subgroupId });
  return {
    ...group,
    objects: group.objects.map((entry) => (entry.pathKey === pathKey ? { ...entry, subgroupId } : entry)),
    displayOrder: objects.map((entry) => entry.pathKey),
    subgroups: subgroups.filter((subgroup) => objects.some((entry) => entry.subgroupId === subgroup.id)),
    nextSubgroupId: destinationId === 'new' ? (group.nextSubgroupId || 1) + 1 : group.nextSubgroupId
  };
}

const GROUP_DRAG_TYPE = 'application/x-iba-group-item';

export default function SortableGroupItems({ group, onMove, onMonitoringDrop, children }) {
  const [dropTarget, setDropTarget] = useState(null);
  const displayObjects = getDisplayObjects(group);
  useEffect(() => {
    const clear = () => setDropTarget(null);
    window.addEventListener('dragend', clear);
    window.addEventListener('drop', clear);
    window.addEventListener('blur', clear);
    return () => {
      window.removeEventListener('dragend', clear);
      window.removeEventListener('drop', clear);
      window.removeEventListener('blur', clear);
    };
  }, []);
  const handlers = (sectionId, index) => ({
    onDragOver(event) {
      const monitoring = Array.from(event.dataTransfer.types).includes('application/x-iba-monitoring-' + group.ip);
      if (!monitoring && !Array.from(event.dataTransfer.types).includes(GROUP_DRAG_TYPE)) return;
      event.preventDefault();
      event.stopPropagation();
      event.dataTransfer.dropEffect = monitoring ? 'copy' : 'move';
      setDropTarget(sectionId);
    },
    onDragLeave(event) {
      if (!event.currentTarget.contains(event.relatedTarget)) setDropTarget(null);
    },
    onDrop(event) {
      const monitoring = Array.from(event.dataTransfer.types).includes('application/x-iba-monitoring-' + group.ip);
      if (!monitoring && !Array.from(event.dataTransfer.types).includes(GROUP_DRAG_TYPE)) return;
      event.preventDefault();
      event.stopPropagation();
      setDropTarget(null);
      if (monitoring) {
        onMonitoringDrop?.(event, group.id, group.ip, sectionId, index);
        return;
      }
      try {
        const item = JSON.parse(event.dataTransfer.getData(GROUP_DRAG_TYPE));
        if (item.groupId === group.id && typeof item.pathKey === 'string') onMove(group.id, item.pathKey, sectionId, index);
      } catch {
        /* Ignore unrelated or invalid drag data. */
      }
    }
  });
  return (
    <FastReadingContext.Provider value={true}>
      {[{ id: 'main' }, ...(group.subgroups || [])].map((section) => {
        const items = displayObjects.filter((item) => (item.subgroupId || 'main') === section.id);
        return (
          <Box
            key={section.id}
            {...handlers(section.id, items.length)}
            sx={{ m: 0.5, minWidth: 0, minHeight: 24, border: '1px solid #46566d', borderRadius: 1, overflow: 'hidden', bgcolor: dropTarget === section.id ? '#26364a' : 'transparent' }}>
            <Box sx={{ px: 1, py: 0.5, fontSize: 11, color: 'text.secondary', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
              {section.label || 'Drop here to remove from subgroup — not graphed'}
            </Box>
            {items.map((item, index) => (
              <Box key={item.pathKey} {...handlers(section.id, index)} sx={{ display: 'flex', alignItems: 'flex-start' }}>
                <Box
                  component="span"
                  draggable
                  aria-label={'Move ' + (item.label || item.path)}
                  title="Drag to reorder or move to a subgroup"
                  onDragStart={(event) => {
                    event.stopPropagation();
                    event.dataTransfer.effectAllowed = 'move';
                    event.dataTransfer.setData(GROUP_DRAG_TYPE, JSON.stringify({ groupId: group.id, pathKey: item.pathKey }));
                  }}
                  onDragEnd={() => setDropTarget(null)}
                  sx={{ display: 'flex', flexShrink: 0, color: 'text.secondary', cursor: 'grab' }}>
                  <DragIndicatorIcon sx={{ fontSize: 16 }} />
                </Box>
                <Box sx={{ flex: 1, minWidth: 0 }}>{children(item)}</Box>
              </Box>
            ))}
          </Box>
        );
      })}
      <Box
        {...handlers('new', 0)}
        aria-label="Drop here to create a subgroup"
        sx={{
          m: 0.5,
          px: 1,
          minHeight: 24,
          border: '1px dashed #617189',
          borderRadius: 1,
          bgcolor: dropTarget === 'new' ? '#304b6b' : 'transparent',
          color: 'text.secondary',
          fontSize: 11,
          overflow: 'hidden',
          textOverflow: 'ellipsis',
          whiteSpace: 'nowrap'
        }}>
        Drop here to create a subgroup +
      </Box>
    </FastReadingContext.Provider>
  );
}
