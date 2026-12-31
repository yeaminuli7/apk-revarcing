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
};

export default config;
