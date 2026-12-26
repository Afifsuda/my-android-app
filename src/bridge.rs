// JavaScript bridge bootstrap for the Linux desktop host.
// Add native message handlers here when Linux-specific capabilities are needed.
pub const INJECTED_BRIDGE: &str = r#"
(() => {
  Object.defineProperty(window, "CctvHost", {
    configurable: false,
    enumerable: true,
    writable: false,
    value: Object.freeze({
      name: "Cctvrumah",
      platform: "linux",
      engine: "webkitgtk",
      isNative: true,
      getDeviceInfo() {
        return JSON.stringify({
          platform: navigator.platform,
          userAgent: navigator.userAgent,
          language: navigator.language
        }, null, 2);
      }
    })
  });
  console.info("[Cctvrumah] Linux GTK/WebKitGTK host ready");
})();
"#;
