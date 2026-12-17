const OFFICIAL_RELEASE_API = 'https://api.github.com/repos/walid1239/Imi-android/releases/tags/v1.0.1';
const PREVIEW_RELEASE_API = 'https://api.github.com/repos/walid1239/Imi-android/releases/tags/imi-preview';

export type AndroidReleaseAsset = {
  url: string;
  size: number;
  digest?: string | null;
};

async function fetchReleaseAsset(
  apiUrl: string,
  preferredNames: string[],
): Promise<{ tagName: string; asset: AndroidReleaseAsset } | null> {
  try {
    const response = await fetch(apiUrl, {
      headers: {
        Accept: 'application/vnd.github+json',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'IMI-release-download',
      },
      cache: 'no-store',
    });
    if (!response.ok) return null;

    const release = (await response.json()) as {
      tag_name?: string;
      assets?: Array<{ name?: string; browser_download_url?: string; size?: number; digest?: string | null }>;
    };
    if (!release.tag_name || !Array.isArray(release.assets)) return null;

    const asset = release.assets.find(
      (item) => item.name && preferredNames.includes(item.name),
    );
    if (!asset?.browser_download_url || typeof asset.size !== 'number') return null;

    return {
      tagName: release.tag_name,
      asset: {
        url: asset.browser_download_url,
        size: asset.size,
        digest: asset.digest,
      },
    };
  } catch {
    return null;
  }
}

export async function getAndroidPreviewAsset(): Promise<{
  tagName: string;
  asset: AndroidReleaseAsset;
} | null> {
  // Check official production release tag v1.0.1 first
  const official = await fetchReleaseAsset(OFFICIAL_RELEASE_API, ['IMI-1.0.1.apk', 'app-release.apk']);
  if (official) return official;

  // Fall back to preview release tag imi-preview
  return fetchReleaseAsset(PREVIEW_RELEASE_API, ['app-debug.apk']);
}
