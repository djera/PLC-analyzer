import { useEffect, useState } from 'react';
import axios from 'axios';
import { getIbaApiUrl } from './ibaApi';

export default function useRecordedSignals(recordingId, wsEndpoint) {
  const [result, setResult] = useState({ recordingId: null, signals: [], error: '' });
  useEffect(() => {
    if (!recordingId) return undefined;
    let cancelled = false;
    setResult({ recordingId: null, signals: [], error: '' });
    const url = getIbaApiUrl('getSignalList', wsEndpoint);
    url.searchParams.set('recordingId', recordingId);
    axios
      .get(url.toString(), { withCredentials: false })
      .then(({ data }) => {
        if (!Array.isArray(data)) throw new Error('Invalid signal list');
        if (!cancelled) setResult({ recordingId, signals: data, error: '' });
      })
      .catch(() => {
        if (!cancelled) setResult({ recordingId, signals: [], error: 'Unable to load signals.' });
      });
    return () => {
      cancelled = true;
    };
  }, [recordingId, wsEndpoint]);
  return {
    loading: !!recordingId && result.recordingId !== recordingId,
    signals: result.recordingId === recordingId ? result.signals : [],
    error: result.recordingId === recordingId ? result.error : ''
  };
}
