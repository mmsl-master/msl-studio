(() => {
  const params = new URLSearchParams(window.location.search);
  const queryApi = params.get("api");
  if (queryApi) {
    localStorage.setItem("msl_api_base_url", queryApi.replace(/\/$/, ""));
  }

  const isLocalHost =
    window.location.hostname === "localhost" ||
    window.location.hostname === "127.0.0.1" ||
    window.location.protocol === "file:";

  const defaultApiBase = isLocalHost
    ? "http://localhost:8080"
    : "https://api.msl-studio.com";

  window.MSL_CONFIG = {
    isLocalHost,
    apiBaseUrl: (localStorage.getItem("msl_api_base_url") || defaultApiBase).replace(/\/$/, "")
  };
})();
