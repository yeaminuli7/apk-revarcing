import "@fontsource-variable/schibsted-grotesk";
import "@fontsource/commit-mono";
import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import "./globals.css";

export const metadata: Metadata = {
  title: { default: "Underdesk", template: "%s · Underdesk" },
  description:
    "Download AI models and run them on your own computer, with chats that are remembered.",
};

export const viewport: Viewport = { themeColor: "#d9e1e4" };

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
