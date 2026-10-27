import { useEffect, useState } from 'react';
import axios from 'axios';
import { getIbaApiUrl } from './ibaApi';

export default function useRecordedSignalData(recordingId, signals, range, maxPoints, wsEndpoint, refresh) {
  const [result, setResult] = useState({ key: '', data: [], loading: false, error: '' });
  const key = JSON.stringify([recordingId, signals.map((signal) => signal.memAddress), range, maxPoints, wsEndpoint, refresh]);
  useEffect(() => {
    if (!recordingId || !signals.length || !range) return undefined;
    const controller = new AbortController();
    let timer;
    setResult({ key, data: [], loading: true, error: '' });
    const fetchRange = async () => {
      try {
        const data = await Promise.all(
          signals.map(async (signal) => {
            const url = getIbaApiUrl('getSignalData', wsEndpoint);
            Object.entries({ recordingId, memAddress: signal.memAddress, from: Math.floor(range[0]), to: Math.ceil(range[1]), maxPoints }).forEach(([name, value]) =>
              url.searchParams.set(name, String(value))
            );
            const response = await axios.get(url.toString(), { withCredentials: false, signal: controller.signal });
            if (!Array.isArray(response.data.points) || response.data.points.length > maxPoints) throw new Error('Invalid recording response');
            return response.data;
          })
        );
        if (controller.signal.aborted) return;
        const pending = data.some((signal) => signal.pending);
        setResult({ key, data, loading: pending, error: '' });
        if (pending) timer = setTimeout(fetchRange, 2000);
      } catch (error) {
        if (!controller.signal.aborted) setResult({ key, data: [], loading: false, error: 'Unable to load this recording range. Try refreshing or zooming into a smaller range.' });
      }
    };
    timer = setTimeout(fetchRange, 200);
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
    // The key contains every request input, including ordered addresses and bounds.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  return result.key === key ? result : { data: [], loading: !!signals.length, error: '' };
}
