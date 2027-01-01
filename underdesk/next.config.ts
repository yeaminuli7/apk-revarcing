import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Ships compiled llama.cpp code, which can't be bundled.
  serverExternalPackages: ["node-llama-cpp"],
  devIndicators: false,
};

export default nextConfig;
