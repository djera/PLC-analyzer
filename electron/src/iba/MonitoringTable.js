import { createContext, memo, useContext, useEffect, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import Box from '@mui/material/Box';
import DragIndicatorIcon from '@mui/icons-material/DragIndicator';
import './MonitoringTable.css';
import ReadingField from './ReadingField';
import MonitoringWriteButton from './MonitoringWriteButton';

const MEMBER_FIELDS = ['values', 'children', 'members'];
const SHOW_PACKED_INSPECTION_DEBUG = false;
const SystemStructVisibility = createContext(false);
export const isValidWriteValue = (input, type) =>
  String(type ?? '')
    .trim()
    .toUpperCase() === 'STRING' ||
  input === '' ||
  input === 'true' ||
  input === 'false' ||
  (/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?$/.test(input) && Number.isFinite(Number(input)));

function downloadDataBlock(value, plcIP) {
  const { dbNumber, ...structure } = value;
  const json = JSON.stringify({ plcIP, DBNumber: dbNumber, ...structure, optimized: value.optimized ?? null }, null, 2);
  const url = URL.createObjectURL(new Blob([json + '\n'], { type: 'application/json;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = `${plcIP}-DB${dbNumber}-${value.name || 'datablock'}`.replace(/[^a-zA-Z0-9._-]/g, '_') + '.json';
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function MonitoringNode({
  value,
  label,
  path,
  keyPath,
  defaultOpen = false,
  databaseFilter = '',
  onGraphValue,
  onSelectObject,
  selectedObjectPathSet,
  groupedAncestorPathSet,
  focusRequest,
  showWriteInputs = false,
  onWriteValue,
  onPeekItem,
  expandRequest
}) {
  const [writeValue, setWriteValue] = useState('');
  const showSystemStructs = useContext(SystemStructVisibility);
  const validWriteValue = isValidWriteValue(writeValue, value?.type);
  const [open, setOpen] = useState(defaultOpen);
  const rowRef = useRef(null);
  const focusPath = focusRequest?.keyPath;
  const isFocusAncestor = !!focusPath && keyPath.length < focusPath.length && keyPath.every((key, index) => key === focusPath[index]);
  const focused = !!focusPath && keyPath.length === focusPath.length && keyPath.every((key, index) => key === focusPath[index]);
  useEffect(() => {
    if (isFocusAncestor) setOpen(true);
    if (focused) rowRef.current?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }, [focusRequest, isFocusAncestor, focused]);
  const expandTarget = expandRequest?.keyPath;
  // Peek expands this row only; descendants remain lazy until opened explicitly.
  const shouldExpand = !!expandTarget && expandTarget.length === keyPath.length && expandTarget.every((key, index) => key === keyPath[index]);
  useEffect(() => {
    if (shouldExpand) setOpen(true);
  }, [expandRequest, shouldExpand]);
  const object = value !== null && typeof value === 'object';
  const valueEntry = object && !Array.isArray(value) && (MEMBER_FIELDS.includes(keyPath[keyPath.length - 2]) || (typeof value.type === 'string' && 'name' in value));
  const boolEntry = valueEntry && String(value.type).trim().toUpperCase() === 'BOOL';
  const dtlEntry = valueEntry && String(value.type).trim().toUpperCase() === 'DTL';
  const arrayEntry = valueEntry && String(value.type).trim().toUpperCase() === 'ARRAY';
  const structEntry = valueEntry && (String(value.type).trim().toUpperCase() === 'STRUCT' || arrayEntry);
  const displayType = arrayEntry
    ? `ARRAY (${Object.keys(value.children ?? {}).length})`
    : structEntry && String(value.structName ?? '').trim().length > 0
    ? String(value.structName)
    : String(value?.type ?? '');
  const interfaceSection = structEntry && !value.rid && (!value.lid || value.lid.length === 0) && ['Input', 'Output', 'InOut', 'Static', 'Temp', 'Constant', 'Return'].includes(String(value.name ?? '').replace(/\[\]$/, ''));
  const databaseEntry = object && !Array.isArray(value) && keyPath[keyPath.length - 2] === 'dbList';
  const inspectableEntry = databaseEntry || (structEntry && !interfaceSection) || dtlEntry;
  const layoutLetter = value?.optimized === true ? 'O' : '';
  const layoutTitle = value?.optimized === true ? 'Optimized DB' : value?.optimized === false ? 'Non-optimized DB' : 'DB layout unknown — inspect the DB to identify it';
  if (databaseEntry && value.systemDb && !showSystemStructs) return null;
  const query = databaseFilter.trim().toLowerCase();
  if (
    databaseEntry &&
    query &&
    ![value.name, value.dbNumber, `DB${value.dbNumber ?? ''}`].some((field) =>
      String(field ?? '')
        .toLowerCase()
        .includes(query)
    )
  )
    return null;
  const branch = object && (!valueEntry || structEntry);
  const displayLabel = databaseEntry ? `${value.name ?? label}${Number(value.dbNumber) === 0 ? '' : ` (DB${value.dbNumber ?? ''})`}` : valueEntry ? String(value.name ?? label) : label;
  const comments = valueEntry ? value.comments ?? {} : {};
  const comment = [comments['en-US'], ...Object.values(comments)].find((text) => typeof text === 'string' && text.trim())?.trim() ?? '';
  const addressLabel = showWriteInputs && object && !Array.isArray(value) ? `${displayLabel} [${value.memAddress ?? 'no memAddress'}]` : displayLabel;
  const debugLabel = comment ? `${addressLabel} - Comment: "${comment}"` : addressLabel;
  const selected = !structEntry && (selectedObjectPathSet?.has(JSON.stringify(keyPath)) || false);
  const entries = branch
    ? Object.entries(value)
        .filter(([key]) => key !== 'relationId' && key !== 'memAddress' && key !== 'packedInspection' && key !== 'systemDb' && key !== 'optimized')
        .filter(([key, child]) => !structEntry || (MEMBER_FIELDS.includes(key) && child !== null && typeof child === 'object'))
        .filter(([key]) => !databaseEntry || (key !== 'name' && key !== 'dbNumber'))
        .sort(([a], [b]) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }))
    : [];
  const item = { value, label: displayLabel, path, keyPath };
  const draggable = !!onSelectObject && valueEntry && !structEntry && String(value.type).trim().toUpperCase() !== 'UNKNOWN' && value.readable !== false;
  // Render CPU databases directly, keeping their source paths intact.
  if (branch && !valueEntry && !Array.isArray(value) && (keyPath.length === 0 || Array.isArray(value.dbList))) {
    const visibleEntries = Array.isArray(value.dbList) ? [['dbList', value.dbList]] : entries;
    return visibleEntries.map(([key, child]) => (
      <MonitoringNode
        key={key}
        value={child}
        label={key}
        path={`${path}.${key}`}
        keyPath={[...keyPath, key]}
        onGraphValue={onGraphValue}
        onSelectObject={onSelectObject}
        selectedObjectPathSet={selectedObjectPathSet}
        groupedAncestorPathSet={groupedAncestorPathSet}
        focusRequest={focusRequest}
        databaseFilter={databaseFilter}
        showWriteInputs={showWriteInputs}
        onWriteValue={onWriteValue}
        onPeekItem={onPeekItem}
        expandRequest={expandRequest}
      />
    ));
  }
  // Hide schema array wrappers while retaining the original paths for selection and live updates.
  if (object && [...MEMBER_FIELDS, 'dbList'].includes(keyPath[keyPath.length - 1] ?? label) && !valueEntry) {
    return Object.entries(value).map(([key, child]) => (
      <MonitoringNode
        key={key}
        value={child}
        label={Array.isArray(value) ? `[${key}]` : key}
        path={`${path}.${key}`}
        keyPath={[...keyPath, Array.isArray(value) ? Number(key) : key]}
        onGraphValue={onGraphValue}
        onSelectObject={onSelectObject}
        selectedObjectPathSet={selectedObjectPathSet}
        groupedAncestorPathSet={groupedAncestorPathSet}
        focusRequest={focusRequest}
        databaseFilter={databaseFilter}
        showWriteInputs={showWriteInputs}
        onWriteValue={onWriteValue}
        onPeekItem={onPeekItem}
        expandRequest={expandRequest}
      />
    ));
  }
  return (
    <li className="iba-db-node">
      <div ref={rowRef} className={`iba-db-row${selected ? ' is-selected' : ''}${focused ? ' is-focused-item' : ''}`}>
        {branch ? (
          <button className="iba-db-toggle" type="button" aria-label={`${open ? 'Collapse' : 'Expand'} ${displayLabel}`} aria-expanded={open} onClick={() => setOpen(!open)}>
            {open ? '−' : '+'}
          </button>
        ) : (
          <span className="iba-db-toggle-space" />
        )}
        <span
          className={`iba-db-icon ${branch && !valueEntry ? 'is-database' : 'is-value'}${databaseEntry ? ' has-layout-marker' : ''}${boolEntry ? ' is-bool' : ''}${structEntry ? ' is-struct' : ''}${
            branch && !valueEntry && groupedAncestorPathSet?.has(JSON.stringify(keyPath)) ? ' has-group-items' : ''
          }`}
          aria-hidden={databaseEntry ? undefined : true}
          role={databaseEntry ? 'img' : undefined}
          aria-label={databaseEntry ? layoutTitle : undefined}
          title={databaseEntry ? layoutTitle : undefined}
        >{databaseEntry ? layoutLetter : null}</span>
        {branch ? (
          <button className="iba-db-label" type="button" onClick={() => setOpen(!open)} aria-expanded={open} title={`${debugLabel}\n${path}`}>
            {debugLabel}
          </button>
        ) : (
          <span className="iba-db-label" title={`${debugLabel}\n${path}`}>
            {debugLabel}
          </span>
        )}
        {valueEntry ? (
          <span className="iba-db-entry-details">
            <span className="iba-db-entry-type" title={value.packedOnly ? 'Inspect the parent IEC_TIMER to read its packed CPU response' : 'Type'}>
              {displayType}
            </span>
            <span className="iba-db-entry-offset" title="Offset">
              {String(value.offset ?? '')}
            </span>
          </span>
        ) : (
          <span className="iba-db-value">{branch ? (entries.length ? '' : Array.isArray(value) ? '[]' : '{}') : String(value)}</span>
        )}
        {showWriteInputs && valueEntry && !structEntry && !dtlEntry && !value.packedOnly && String(value.type).trim().toUpperCase() !== 'UNKNOWN' && (
          <>
            <input
              className={`iba-db-reading iba-db-write-input${writeValue !== '' ? ' has-actual-value' : ''}`}
              type="text"
              value={writeValue}
              aria-label={`Value to download for ${displayLabel}`}
              aria-invalid={!validWriteValue}
              autoComplete="off"
              spellCheck={false}
              onChange={(event) => setWriteValue(event.target.value)}
            />
            <MonitoringWriteButton item={item} writeValue={writeValue} validWriteValue={validWriteValue} onWriteValue={onWriteValue} />
          </>
        )}
        {valueEntry && <ReadingField ip={keyPath[0]} value={value} label={displayLabel} hidden={structEntry} />}
        {SHOW_PACKED_INSPECTION_DEBUG && value?.packedOnly && String(value.actualValue ?? '').length > 0 && (
          <small title="Unverified IEC_TIMER packed offsets; TIME values are milliseconds" style={{ color: '#d6ad62', marginLeft: 4 }}>provisional</small>
        )}
        {databaseEntry && (
          <button
            className="iba-db-download"
            type="button"
            aria-label={`Download ${displayLabel} JSON`}
            title="Download DB JSON including comments"
            onClick={(event) => {
              event.stopPropagation();
              downloadDataBlock(value, keyPath[0]);
            }}>
            <svg width="14" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
              <path d="M8 2v8m-3-3 3 3 3-3M3 11v3h10v-3" strokeLinecap="round" strokeLinejoin="round" />
            </svg>
          </button>
        )}
        {inspectableEntry && onPeekItem && (
          <button className="iba-db-peek" type="button" aria-label={`Peek ${displayLabel}`} title={dtlEntry ? `Read date and time for ${displayLabel}` : `Expand and peek ${displayLabel}`} onClick={() => onPeekItem(item)}>
            <svg width="11" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
              <circle cx="6.5" cy="6.5" r="4.5" />
              <path d="m10 10 4 4" strokeLinecap="round" />
            </svg>
          </button>
        )}
        {!(inspectableEntry && onPeekItem && !dtlEntry) && object && onSelectObject ? (
          !valueEntry || structEntry ? (
            <span className="iba-db-select" aria-hidden="true" style={{ visibility: 'hidden', flexShrink: 0 }} />
          ) : (
            <input
              className="iba-db-select"
              type="checkbox"
              style={String(value.type).trim().toUpperCase() === 'UNKNOWN' || value.readable === false ? { visibility: 'hidden' } : undefined}
              checked={selected}
              disabled={value.packedOnly}
              aria-label={`Select ${displayLabel}`}
              onChange={() => onSelectObject(item)}
            />
          )
        ) : null}
        {onSelectObject && (
          <Box
            component="span"
            draggable={draggable}
            aria-hidden={!draggable || undefined}
            aria-label={draggable ? `Drag ${displayLabel} to a group` : undefined}
            title={draggable ? 'Drag to a selected group with the same session IP' : undefined}
            onDragStart={(event) => {
              if (!draggable) {
                event.preventDefault();
                return;
              }
              event.stopPropagation();
              event.dataTransfer.effectAllowed = 'copy';
              event.dataTransfer.setData('application/x-iba-monitoring-' + keyPath[0], JSON.stringify(keyPath));
            }}
            sx={{ display: 'flex', width: 16, flexShrink: 0, visibility: draggable ? 'visible' : 'hidden', color: 'text.secondary', cursor: 'grab', '&:active': { cursor: 'grabbing' } }}>
            <DragIndicatorIcon sx={{ fontSize: 16 }} />
          </Box>
        )}
        {!branch && onGraphValue && (typeof value === 'number' || typeof value === 'boolean') && (
          <button className="iba-db-graph" type="button" aria-label={`Graph ${label}`} onClick={() => onGraphValue(item)}>
            ↗
          </button>
        )}
      </div>
      {value?.packedInspection?.error && (
        <Box role="alert" sx={{ ml: '30px', color: 'error.main', fontSize: 12, overflowWrap: 'anywhere' }}>
          Peek failed: {value.packedInspection.error}
        </Box>
      )}
      {SHOW_PACKED_INSPECTION_DEBUG && open && value?.packedInspection && (
        <pre style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', padding: '8px 16px', userSelect: 'text' }}>
          {JSON.stringify(value.packedInspection, null, 2)}
        </pre>
      )}
      {branch && open && (
        <ul className="iba-db-children">
          {entries.map(([key, child]) => (
            <MonitoringNode
              key={key}
              value={child}
              label={Array.isArray(value) ? `[${key}]` : key}
              path={`${path}.${key}`}
              keyPath={[...keyPath, Array.isArray(value) ? Number(key) : key]}
              onGraphValue={onGraphValue}
              onSelectObject={onSelectObject}
              selectedObjectPathSet={selectedObjectPathSet}
              groupedAncestorPathSet={groupedAncestorPathSet}
              focusRequest={focusRequest}
              databaseFilter={databaseFilter}
              showWriteInputs={showWriteInputs}
              onWriteValue={onWriteValue}
              onPeekItem={onPeekItem}
              expandRequest={expandRequest}
            />
          ))}
        </ul>
      )}
    </li>
  );
}

MonitoringNode.propTypes = {
  expandRequest: PropTypes.shape({ keyPath: PropTypes.array.isRequired }),
  databaseFilter: PropTypes.string,
  groupedAncestorPathSet: PropTypes.instanceOf(Set),
  focusRequest: PropTypes.shape({ keyPath: PropTypes.array.isRequired }),
  showWriteInputs: PropTypes.bool,
  onWriteValue: PropTypes.func,
  onPeekItem: PropTypes.func,
  value: PropTypes.any,
  label: PropTypes.string,
  path: PropTypes.string,
  keyPath: PropTypes.array,
  defaultOpen: PropTypes.bool,
  onGraphValue: PropTypes.func,
  onSelectObject: PropTypes.func,
  selectedObjectPathSet: PropTypes.instanceOf(Set)
};

function MonitoringTable({
  data,
  label = 'data',
  path = 'data',
  keyPath = [],
  onGraphValue,
  onSelectObject,
  selectedObjectPathSet,
  groupedAncestorPathSet,
  focusRequest,
  fillHeight = true,
  databaseFilter = '',
  constrainWidth = false,
  showWriteInputs = false,
  showSystemStructs = false,
  onWriteValue,
  onPeekItem
}) {
  const [expandRequest, setExpandRequest] = useState(null);
  const peekItem = (item) => {
    setExpandRequest({ keyPath: [...item.keyPath] });
    onPeekItem?.(item);
  };
  return (
    <SystemStructVisibility.Provider value={showSystemStructs}>
    <Box className={`iba-db-tree${constrainWidth ? ' iba-db-tree-contained' : ''}`} sx={{ height: fillHeight ? '100%' : 'auto', overflow: 'auto', ...(constrainWidth ? { overflowX: 'hidden' } : {}) }}>
      <ul className="iba-db-root" aria-label="Monitoring data">
        <MonitoringNode
          label={label}
          value={data}
          path={path}
          keyPath={keyPath}
          defaultOpen
          onGraphValue={onGraphValue}
          onSelectObject={onSelectObject}
          selectedObjectPathSet={selectedObjectPathSet}
          groupedAncestorPathSet={groupedAncestorPathSet}
          focusRequest={focusRequest}
          databaseFilter={databaseFilter}
          showWriteInputs={showWriteInputs}
          onWriteValue={onWriteValue}
          onPeekItem={onPeekItem ? peekItem : undefined}
          expandRequest={expandRequest}
        />
      </ul>
    </Box>
    </SystemStructVisibility.Provider>
  );
}

MonitoringTable.propTypes = {
  showSystemStructs: PropTypes.bool,
  constrainWidth: PropTypes.bool,
  databaseFilter: PropTypes.string,
  groupedAncestorPathSet: PropTypes.instanceOf(Set),
  focusRequest: PropTypes.shape({ keyPath: PropTypes.array.isRequired }),
  showWriteInputs: PropTypes.bool,
  onWriteValue: PropTypes.func,
  onPeekItem: PropTypes.func,
  data: PropTypes.any,
  label: PropTypes.string,
  path: PropTypes.string,
  keyPath: PropTypes.array,
  onGraphValue: PropTypes.func,
  onSelectObject: PropTypes.func,
  selectedObjectPathSet: PropTypes.instanceOf(Set),
  fillHeight: PropTypes.bool
};

export default memo(MonitoringTable);
