export function getIbaApiUrl(endpoint, wsEndpoint) {
  const basePath = process.env.REACT_APP_IBA_LOCALHOST?.trim() ? '/api/' : '/iba/api/';
  const url = new URL(`${basePath}${endpoint}`, wsEndpoint);
  url.protocol = url.protocol === 'wss:' ? 'https:' : 'http:';
  return url;
}
