// Сборка query-строки для GET-запросов.
//
// URLSearchParams кодирует «+» как «%2B», поэтому смещение RFC3339
// («+03:00») не превращается в пробел. Пустые значения не отправляются,
// а false и 0 сохраняются (например, unreadOnly=false, afterId=0).
export function buildQuery(params = {}) {
  const search = new URLSearchParams();

  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === "") {
      continue;
    }
    search.set(key, String(value));
  }

  const query = search.toString();
  return query ? `?${query}` : "";
}
