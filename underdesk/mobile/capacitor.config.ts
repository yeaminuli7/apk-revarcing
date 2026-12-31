import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.underdesk.app",
  appName: "Underdesk",
  webDir: "dist",
  server: {
    // Serve the bundled files from the app itself, never from the network.
    androidScheme: "https",
    cleartext: false,
  },
  android: {
    allowMixedContent: false,
    webContentsDebuggingEnabled: false,
  },
  plugins: {
    // Capacitor 9's SystemBars plugin handles the status bar and the navigation
    // bar. `css` makes it publish the inset sizes as `--safe-area-inset-*`
    // variables, which is what the page pads itself with when the WebView's own
    // env(safe-area-inset-*) reports 0 (a known problem on some Android builds).
    // `initialViewportFitValueHint: cover` matches the viewport meta tag in
    // index.html, so the WebView does not also pad the page natively.
    SystemBars: {
      insetsHandling: "css",
      initialViewportFitValueHint: "cover",
    },
  },
};

export default config;
