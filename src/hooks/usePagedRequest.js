import { useCallback, useEffect, useRef, useState } from "react";

const initialState = { status: "loading", items: [], page: 0, totalItems: 0, data: null, error: null };

/**
 * Loads a paged endpoint and appends further pages. `request(page, signal)` must be memoised:
 * a new identity restarts from the first page. Superseded requests are aborted and their
 * responses ignored, so a slow earlier search can never overwrite a newer one.
 */
export function usePagedRequest(request) {
  const [state, setState] = useState(initialState);
  const controllerRef = useRef(null);

  const load = useCallback(async (page) => {
    controllerRef.current?.abort();
    const controller = new AbortController();
    controllerRef.current = controller;
    setState((current) => ({ ...current, status: page === 0 ? "loading" : "loading-more", error: null }));
    try {
      const { data } = await request(page, controller.signal);
      if (controller.signal.aborted) return;
      setState((current) => {
        const known = new Set(page === 0 ? [] : current.items.map((item) => item.id));
        return {
          status: "ready",
          items: page === 0 ? data.items : [...current.items, ...data.items.filter((item) => !known.has(item.id))],
          page,
          totalItems: data.totalItems,
          data,
          error: null,
        };
      });
    } catch (error) {
      if (controller.signal.aborted) return;
      setState((current) => page === 0
        ? { ...initialState, status: "error", error }
        : { ...current, status: "ready", error });
    }
  }, [request]);

  useEffect(() => {
    void load(0);
    return () => controllerRef.current?.abort();
  }, [load]);

  const pageSize = state.data?.size ?? 0;
  return {
    ...state,
    hasMore: (state.page + 1) * pageSize < state.totalItems,
    loadMore: () => load(state.page + 1),
    reload: () => load(0),
  };
}
