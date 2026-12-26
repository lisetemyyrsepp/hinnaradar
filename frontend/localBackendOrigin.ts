/** Resolve only a local HTTP backend; never accept an arbitrary remote origin. */
export function localBackendOrigin(configuredPort: string | undefined): string {
  const port = configuredPort ?? '8080';
  if (!/^[0-9]{1,5}$/.test(port) || Number(port) < 1 || Number(port) > 65535) {
    throw new Error('HINNARADAR_BACKEND_PORT must be an integer from 1 to 65535');
  }
  return 'http://127.0.0.1:' + Number(port);
}
