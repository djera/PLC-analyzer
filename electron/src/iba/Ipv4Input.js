import { useRef } from 'react';
import PropTypes from 'prop-types';
import { Box, Typography } from '@mui/material';

function Ipv4Input({ value, onChange, label = 'PLC IP address' }) {
  const inputs = useRef([]);
  const parts = value.split('.');
  while (parts.length < 4) parts.push('');
  const focusPart = (index) => {
    inputs.current[index]?.focus();
    inputs.current[index]?.select();
  };
  const updatePart = (index, next) => {
    if (!/^\d{0,3}$/.test(next) || Number(next) > 255) return;
    const updated = [...parts];
    updated[index] = next;
    onChange(updated.join('.'));
    if (next.length === 3 && index < 3) focusPart(index + 1);
  };

  return (
    <Box
      role="group"
      aria-label={label}
      sx={{
        position: 'relative',
        display: 'flex',
        alignItems: 'center',
        width: 180,
        minWidth: 124,
        flex: '0 1 180px',
        height: 40,
        px: 0.5,
        border: '1px solid #617189',
        borderRadius: 1,
        '&:focus-within': { borderColor: 'primary.main', boxShadow: '0 0 0 1px #8abaff' }
      }}>
      <Typography component="span" sx={{ position: 'absolute', top: -9, left: 8, px: 0.5, bgcolor: 'background.paper', color: 'text.secondary', fontSize: 11 }}>
        {label}
      </Typography>
      {parts.map((part, index) => (
        <Box key={index} sx={{ display: 'flex', alignItems: 'center', minWidth: 0, flex: 1 }}>
          {index > 0 && (
            <Box component="span" aria-hidden="true" sx={{ color: 'text.secondary' }}>
              .
            </Box>
          )}
          <Box
            component="input"
            ref={(element) => {
              inputs.current[index] = element;
            }}
            value={part}
            aria-label={`IP address octet ${index + 1}`}
            inputMode="numeric"
            pattern="[0-9]{1,3}"
            required
            autoComplete="off"
            onChange={(event) => updatePart(index, event.target.value)}
            onPaste={(event) => {
              const pasted = event.clipboardData.getData('text').trim();
              if (!pasted.includes('.')) return;
              event.preventDefault();
              const octets = pasted.split('.');
              if (octets.length === 4 && octets.every((octet) => /^\d{1,3}$/.test(octet) && Number(octet) <= 255)) {
                onChange(octets.map(Number).join('.'));
                focusPart(3);
              }
            }}
            onKeyDown={(event) => {
              const input = event.currentTarget;
              if (event.key === '.' && index < 3 && part) {
                event.preventDefault();
                focusPart(index + 1);
              } else if (event.key === 'ArrowRight' && input.selectionStart === part.length && index < 3) {
                event.preventDefault();
                focusPart(index + 1);
              } else if (((event.key === 'ArrowLeft' && input.selectionStart === 0) || (event.key === 'Backspace' && !part)) && index > 0) {
                event.preventDefault();
                focusPart(index - 1);
              }
            }}
            sx={{ width: '100%', minWidth: 0, p: '6px 0', border: 0, outline: 0, background: 'transparent', color: 'text.primary', textAlign: 'center', font: '13px monospace' }}
          />
        </Box>
      ))}
    </Box>
  );
}

Ipv4Input.propTypes = { value: PropTypes.string.isRequired, onChange: PropTypes.func.isRequired };
export default Ipv4Input;
