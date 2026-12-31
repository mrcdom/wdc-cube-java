import path from "node:path"
import { defineConfig } from "vite"

const here = import.meta.dirname
const bridges = path.resolve(here, "../../../br.com.wdc.framework/br.com.wdc.framework.cube.remote")

// The shell takes the bridge from its sources; their own dependencies (the protocol's @noble/*) resolve from their
// folders, and React from this shell's, one copy in the bundle
export default defineConfig({
  root: "src",
  base: "./",
  publicDir: path.resolve(here, "public"),
  resolve: {
    alias: [
      { find: /^@root\/(.*)$/, replacement: path.resolve(here, "src/scripts") + "/$1" },
      { find: /^wdc-cube-java-remote-bridge$/, replacement: `${bridges}/remote.bridge.typescript/src/index.ts` },
      { find: /^wdc-cube-java-remote-bridge-react$/, replacement: `${bridges}/remote.bridge.react/src/index.tsx` },
    ],
    dedupe: ["react", "react-dom"],
  },
  build: {
    outDir: path.resolve(here, "../../../../work/deployment/remote.shell.react"),
    emptyOutDir: true,
    // one bundle: the shell is the whole application, its views registered at start
    chunkSizeWarningLimit: 1024,
  },
})
