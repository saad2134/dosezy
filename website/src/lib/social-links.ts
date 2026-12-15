export type SocialPlatformId =
  | 'github'
  | 'issues'
  | 'discussions'
  | 'releases'
  | 'sponsor'
  | 'linkedin'
  | 'x'
  | 'youtube'
  | 'reddit'
  | 'facebook'
  | 'instagram'
  | 'tiktok'
  | 'bluesky'
  | 'threads';

export interface SocialItem {
  id: SocialPlatformId;
  name: string;
  handle?: string;
  title: string;
  href: string;
  paths: readonly string[];
  hoverClass?: string;
  enabled: boolean;
  showInFooter?: boolean;
  category?: 'social' | 'development' | 'community';
}

/**
 * Single source of truth for all Dosezy social profiles, development shortcuts,
 * footer icons, Schema.org `sameAs` links, and backlink redirects (e.g. dosezy.app/x).
 */
export const SOCIAL_LINKS: Record<SocialPlatformId, SocialItem> = {
  github: {
    id: 'github',
    name: 'GitHub',
    handle: 'saad2134/dosezy',
    title: 'GitHub Repository',
    href: 'https://github.com/saad2134/dosezy',
    paths: ['/github', '/gh', '/repo'],
    hoverClass: 'hover:bg-white/[0.1] hover:text-white',
    enabled: true,
    showInFooter: true,
    category: 'development',
  },
  linkedin: {
    id: 'linkedin',
    name: 'LinkedIn',
    handle: 'dosezy',
    title: 'LinkedIn (Dosezy)',
    href: 'https://www.linkedin.com/company/dosezy',
    paths: ['/linkedin', '/in'],
    hoverClass: 'hover:bg-sky-500/15 hover:text-sky-400',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  x: {
    id: 'x',
    name: 'X (Twitter)',
    handle: '@dosezyapp',
    title: 'X / Twitter (@dosezyapp)',
    href: 'https://x.com/dosezyapp',
    paths: ['/twitter', '/x'],
    hoverClass: 'hover:bg-white/[0.1] hover:text-white',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  youtube: {
    id: 'youtube',
    name: 'YouTube',
    handle: '@dosezyapp',
    title: 'YouTube Channel (@dosezyapp)',
    href: 'https://www.youtube.com/@dosezyapp',
    paths: ['/youtube', '/yt'],
    hoverClass: 'hover:bg-red-500/15 hover:text-red-500',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  reddit: {
    id: 'reddit',
    name: 'Reddit',
    handle: 'r/Dosezy',
    title: 'Reddit Community (r/Dosezy)',
    href: 'https://www.reddit.com/r/Dosezy/',
    paths: ['/reddit', '/r'],
    hoverClass: 'hover:bg-orange-500/15 hover:text-orange-500',
    enabled: true,
    showInFooter: true,
    category: 'community',
  },
  facebook: {
    id: 'facebook',
    name: 'Facebook',
    handle: '@dosezyapp',
    title: 'Facebook (@dosezyapp)',
    href: 'https://www.facebook.com/dosezyapp',
    paths: ['/facebook', '/fb'],
    hoverClass: 'hover:bg-blue-600/15 hover:text-blue-500',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  instagram: {
    id: 'instagram',
    name: 'Instagram',
    handle: '@dosezyapp',
    title: 'Instagram (@dosezyapp)',
    href: 'https://www.instagram.com/dosezyapp',
    paths: ['/instagram', '/ig'],
    hoverClass: 'hover:bg-pink-500/15 hover:text-pink-500',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  tiktok: {
    id: 'tiktok',
    name: 'TikTok',
    handle: '@dosezyapp',
    title: 'TikTok (@dosezyapp)',
    href: 'https://www.tiktok.com/@dosezyapp',
    paths: ['/tiktok', '/tt'],
    hoverClass: 'hover:bg-fuchsia-500/15 hover:text-fuchsia-400',
    enabled: true,
    showInFooter: true,
    category: 'social',
  },
  bluesky: {
    id: 'bluesky',
    name: 'Bluesky',
    handle: '@dosezy.attenomy.com',
    title: 'Bluesky (@dosezy.attenomy.com)',
    href: 'https://bsky.app/profile/dosezy.attenomy.com',
    paths: ['/bluesky', '/bsky'],
    enabled: true,
    showInFooter: false,
    category: 'social',
  },
  issues: {
    id: 'issues',
    name: 'Issues',
    title: 'GitHub Issues',
    href: 'https://github.com/saad2134/dosezy/issues',
    paths: ['/issues'],
    enabled: true,
    showInFooter: false,
    category: 'development',
  },
  discussions: {
    id: 'discussions',
    name: 'Discussions',
    title: 'GitHub Discussions',
    href: 'https://github.com/saad2134/dosezy/discussions',
    paths: ['/discussions', '/community'],
    enabled: true,
    showInFooter: false,
    category: 'community',
  },
  releases: {
    id: 'releases',
    name: 'Releases',
    title: 'GitHub Releases',
    href: 'https://github.com/saad2134/dosezy/releases',
    paths: ['/releases'],
    enabled: true,
    showInFooter: false,
    category: 'development',
  },
  sponsor: {
    id: 'sponsor',
    name: 'Sponsor & Funding',
    title: 'Sponsor Dosezy on GitHub',
    href: 'https://github.com/sponsors/saad2134',
    paths: ['/sponsor', '/donate'],
    enabled: true,
    showInFooter: false,
    category: 'development',
  },
  // Placeholders for future accounts (currently disabled)
  threads: {
    id: 'threads',
    name: 'Threads',
    handle: '@dosezyapp',
    title: 'Threads (@dosezyapp)',
    href: 'https://www.threads.net/@dosezyapp',
    paths: ['/threads'],
    enabled: false,
    showInFooter: false,
    category: 'social',
  },
};

/** Enabled items exported for general UI consumption. */
export const activeSocialLinks: SocialItem[] = Object.values(SOCIAL_LINKS).filter(
  (item) => item.enabled
);

/** Enabled social items rendered in the footer icon bar. */
export const footerSocialLinks: SocialItem[] = activeSocialLinks.filter(
  (item) => item.showInFooter
);

/** Canonical URLs exported for structured JSON-LD Schema.org metadata. */
export const socialSameAs: string[] = activeSocialLinks
  .filter((item) => item.category === 'social' || item.id === 'github' || item.id === 'reddit')
  .map((item) => item.href);

/** Key-value mapping of redirect path to external destination for astro.config.mjs. */
export const socialRedirects: Record<string, string> = activeSocialLinks.reduce<
  Record<string, string>
>((acc, item) => {
  for (const path of item.paths) {
    acc[path] = item.href;
  }
  return acc;
}, {});

export const socialRedirectsMap = socialRedirects;

/** Normalized backlink paths used to exclude redirect stubs from sitemap indexing. */
export const socialRedirectPaths: Set<string> = new Set(Object.keys(socialRedirects));
