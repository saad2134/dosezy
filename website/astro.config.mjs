// @ts-check
import { defineConfig } from 'astro/config';
import tailwindcss from '@tailwindcss/vite';
import react from '@astrojs/react';
import sitemap from '@astrojs/sitemap';
import { socialRedirectsMap, socialRedirectPaths } from './src/lib/social-links';
import { errorPagePaths } from './src/lib/error-pages';

// https://astro.build/config
export default defineConfig({
  site: 'https://dosezy.app',
  redirects: socialRedirectsMap,
  integrations: [
    react(),
    sitemap({
      filter: (page) => {
        const pathname = new URL(page).pathname.replace(/\/+$/, '') || '/';
        return !socialRedirectPaths.has(pathname) && !errorPagePaths.has(pathname);
      },
    }),
  ],
  vite: {
    plugins: [tailwindcss()],
  },
});
