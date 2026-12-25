import { defineConfig } from "vitest/config"

export default defineConfig({
  test: {
    environment: "node",
    include: ["test/**/*.test.ts"],
    setupFiles: ["../remote.bridge.typescript/test/browserGlobals.ts"],
  },
})
