export const API = (
  process.env.NEXT_PUBLIC_BACKEND_URL || "http://localhost:8080"
).replace(/\/$/, "");

export function backendUrl(base, path) {
  let url;
  try {
    url = new URL(base);
  } catch {
    throw new Error("Invalid backend URL.");
  }
  const loopback =
    url.protocol === "http:" &&
    ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname);
  if (
    (!loopback && url.protocol !== "https:") ||
    url.username ||
    url.password ||
    url.search ||
    url.hash
  )
    throw new Error("Backend must use HTTPS or a local development URL.");
  if (!path.startsWith("/") || path.startsWith("//"))
    throw new Error("Invalid backend path.");
  return `${base.replace(/\/$/, "")}${path}`;
}
export function apiUrl(path) {
  return backendUrl(API, path);
}

export async function request(path, token, options = {}) {
  const { timeoutMs = 45000, signal, ...fetchOptions } = options;
  if (!Number.isFinite(timeoutMs) || timeoutMs <= 0)
    throw new Error("Invalid request timeout.");
  const url = apiUrl(path);
  const headers = {
    ...(options.body && !(options.body instanceof FormData)
      ? { "Content-Type": "application/json" }
      : {}),
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
  };
  const controller = new AbortController();
  const abortFromCaller = () => controller.abort();
  if (signal?.aborted) controller.abort();
  else signal?.addEventListener("abort", abortFromCaller, { once: true });
  let timer;
  let timedOut = false;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => {
      timedOut = true;
      controller.abort();
      reject(
        new Error(
          "The backend did not respond in time. Check that the backend is running, then try again.",
        ),
      );
    }, timeoutMs);
  });
  try {
    const operation = (async () => {
      let response;
      try {
        response = await fetch(url, {
          ...fetchOptions,
          headers: { ...headers, ...fetchOptions.headers },
          signal: controller.signal,
          cache: "no-store",
        });
      } catch (error) {
        if (controller.signal.aborted) throw error;
        throw new Error(
          "Cannot reach the backend. Check that it is running and that its URL and CORS settings are correct.",
        );
      }
      if (!response.ok) {
        let detail = "";
        try {
          const value = await response.json();
          detail = value.detail || value.message || "";
        } catch {
          /* status is enough */
        }
        const failure = new Error(
          detail || `Request failed (${response.status})`,
        );
        failure.status = response.status;
        throw failure;
      }
      if (response.status === 204) return null;
      const text = await response.text();
      return text ? JSON.parse(text) : null;
    })();
    return await Promise.race([operation, timeout]);
  } catch (error) {
    if (timedOut)
      throw new Error(
        "The backend did not respond in time. Check that the backend is running, then try again.",
      );
    throw error;
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener("abort", abortFromCaller);
  }
}
export const post = (data) => ({ method: "POST", body: JSON.stringify(data) });
