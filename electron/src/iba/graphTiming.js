// Collect every incoming sample, but publish chart updates at 10 frames/second.
export const GRAPH_REFRESH_MS = 100;
// Smooth viewport motion independently of incoming sample batches.
export const GRAPH_SCROLL_MS = 1000 / 120;
