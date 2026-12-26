import { describe, expect, it } from 'vitest';
import { localBackendOrigin } from '../../localBackendOrigin';

describe('local backend origin', () => {
  it('uses the original port when no override is supplied', () => {
    expect(localBackendOrigin(undefined)).toBe('http://127.0.0.1:8080');
  });
  it.each(['8081', '9090', '1', '65535'])('accepts a valid port: %s', port => {
    expect(localBackendOrigin(port)).toBe('http://127.0.0.1:' + port);
  });
  it.each(['', '0', '65536', '-1', 'abc', 'http://example.test', '8081/', ' 8081', '1e3', '1.5'])
    ('rejects invalid port configuration: %s', port => {
      expect(() => localBackendOrigin(port)).toThrow('HINNARADAR_BACKEND_PORT');
    });
});
