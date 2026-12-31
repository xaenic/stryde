const { createRequire } = require('node:module')

const requireFromZpm = createRequire(require.resolve('@zeppos/zpm'))
const pluginPath = requireFromZpm.resolve('rollup-plugin-esbuild')
const esbuildPlugin = requireFromZpm(pluginPath)

// ZPM's esbuild step skips node_modules by default. Include ZML so its class
// fields are lowered before Zeus wraps the watch code and sends it to QJSC.
require.cache[pluginPath].exports = {
  ...esbuildPlugin,
  __esModule: true,
  default(options) {
    return esbuildPlugin.default({
      ...options,
      exclude: /node_modules[\\/](?!@zeppos[\\/]zml(?:[\\/]|$))/,
    })
  },
}
