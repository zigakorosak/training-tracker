// Bundles src/main.ts and the Kotlin parser (compiled to JS by ../parser: ./gradlew :training:jsProductionLibraryDistribution)
// into one main.js, as Obsidian expects.
import esbuild from 'esbuild'
import { fileURLToPath } from 'node:url'

const core = fileURLToPath(new URL('../parser/training/build/dist/js/productionLibrary/training-core.mjs', import.meta.url))

await esbuild.build({
  entryPoints: ['src/main.ts'],
  bundle: true,
  format: 'cjs',
  target: 'es2018',
  platform: 'browser',
  outfile: 'dist/main.js',
  external: ['obsidian', 'electron', '@codemirror/*', '@lezer/*'],
  alias: { 'training-core': core },
  minify: true,
  legalComments: 'none',
  logLevel: 'info',
})
