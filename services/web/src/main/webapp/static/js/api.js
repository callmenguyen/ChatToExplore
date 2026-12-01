// Read API client (Timeline.md §5). Errors carry the server's message when it sent one.
export function createApi(base) {
  async function getJson(path) {
    const response = await fetch(base + path, { headers: { Accept: 'application/json' } });
    if (!response.ok) {
      let message = `Máy chủ trả lỗi ${response.status}`;
      try { message = (await response.json()).message || message; } catch { /* body was not JSON */ }
      throw new Error(message);
    }
    return response.json();
  }
  return {
    async datasetVersion() { return (await getJson('/api/dataset-version')).version; },
    chunk(after, limit) {
      const cursor = after ? `&after=${encodeURIComponent(after)}` : '';
      return getJson(`/api/figures?limit=${limit}${cursor}`);
    },
    unknown() { return getJson('/api/figures/unknown'); },
  };
}
