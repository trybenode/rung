/** @type {import('next').NextConfig} */
const staticExport = process.env.RUNG_STATIC_EXPORT === 'true';
const nextConfig = {
  /* config options here */
  ...(staticExport ? { output: 'export' } : { cacheComponents: true, partialPrefetching: true }),
  reactCompiler: true,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
