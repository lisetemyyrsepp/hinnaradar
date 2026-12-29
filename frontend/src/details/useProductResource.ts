import { useEffect, useState } from 'react';
import { ApiError } from '../api/errors';

type LoadResource<T> = (id: number, signal?: AbortSignal) => Promise<T>;

export type ProductResourceState<T> =
  | { status: 'loading' }
  | { status: 'success'; data: T }
  | { status: 'error'; httpStatus?: number; code?: string };

interface Snapshot<T> {
  revision: number;
  id: number;
  load: LoadResource<T>;
  state: ProductResourceState<T>;
}

/** Key the consuming component by product ID. Each explicit retry is a new revision. */
export function useProductResource<T>(id: number, load: LoadResource<T>) {
  const [revision, setRevision] = useState(0);
  const [snapshot, setSnapshot] = useState<Snapshot<T> | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    void load(id, controller.signal).then(
      data => {
        if (!controller.signal.aborted) {
          setSnapshot({ id, load, revision, state: { status: 'success', data } });
        }
      },
      error => {
        if (!controller.signal.aborted) {
          setSnapshot({
            id, load, revision,
            state: {
              status: 'error',
              httpStatus: error instanceof ApiError ? error.status : undefined,
              code: error instanceof ApiError ? error.code : undefined,
            },
          });
        }
      },
    );
    return () => controller.abort();
  }, [id, load, revision]);

  const state: ProductResourceState<T> =
    snapshot?.id === id && snapshot.load === load && snapshot.revision === revision
      ? snapshot.state : { status: 'loading' };

  return { state, retry: () => setRevision(previous => previous + 1) };
}
