/**
 * Real Android App Launcher via Intent URIs for Mobile Chrome / PWA.
 * Opens native installed apps (e.g. YouTube app directly, NOT browser) when running on Android.
 */

export interface LaunchedAppAction {
  appName: string;
  searchQuery?: string;
  intentUrl: string;
  packageName?: string;
}

const APP_PACKAGES: Array<{ match: RegExp; pkg: string; label: string }> = [
  { match: /youtube/i, pkg: 'com.google.android.youtube', label: 'YouTube' },
  { match: /whatsapp/i, pkg: 'com.whatsapp', label: 'WhatsApp' },
  { match: /instagram|insta\b/i, pkg: 'com.instagram.android', label: 'Instagram' },
  { match: /telegram/i, pkg: 'org.telegram.messenger', label: 'Telegram' },
  { match: /facebook|fb\b/i, pkg: 'com.facebook.katana', label: 'Facebook' },
  { match: /snapchat/i, pkg: 'com.snapchat.android', label: 'Snapchat' },
  { match: /spotify/i, pkg: 'com.spotify.music', label: 'Spotify' },
  { match: /maps|google maps/i, pkg: 'com.google.android.apps.maps', label: 'Google Maps' },
  { match: /chrome/i, pkg: 'com.android.chrome', label: 'Chrome' },
  { match: /gmail|mail/i, pkg: 'com.google.android.gm', label: 'Gmail' },
  { match: /calendar/i, pkg: 'com.google.android.calendar', label: 'Google Calendar' },
  { match: /drive/i, pkg: 'com.google.android.apps.docs', label: 'Google Drive' },
  { match: /play store/i, pkg: 'com.android.vending', label: 'Play Store' },
  { match: /phone|dialer|call/i, pkg: 'com.google.android.dialer', label: 'Phone' },
  { match: /messages|sms/i, pkg: 'com.google.android.apps.messaging', label: 'Messages' },
  { match: /camera/i, pkg: 'com.android.camera', label: 'Camera' },
  { match: /photos|gallery/i, pkg: 'com.google.android.apps.photos', label: 'Photos' },
  { match: /clock|alarm/i, pkg: 'com.google.android.deskclock', label: 'Clock' },
  { match: /calculator/i, pkg: 'com.google.android.calculator', label: 'Calculator' },
  { match: /settings/i, pkg: 'com.android.settings', label: 'Settings' },
  { match: /amazon/i, pkg: 'in.amazon.mShop.android.shopping', label: 'Amazon' },
  { match: /flipkart/i, pkg: 'com.flipkart.android', label: 'Flipkart' },
  { match: /netflix/i, pkg: 'com.netflix.mediaclient', label: 'Netflix' },
];

export function buildNativeAppIntentUrl(appName: string, searchQuery?: string): LaunchedAppAction {
  const lower = appName.trim().toLowerCase();
  const query = searchQuery?.trim();

  if (lower.includes('youtube')) {
    if (query) {
      const encoded = encodeURIComponent(query);
      // Android Intent URI explicitly targeting com.google.android.youtube package so Chrome launches the YouTube App, NOT browser
      return {
        appName: 'YouTube',
        searchQuery: query,
        packageName: 'com.google.android.youtube',
        intentUrl: `intent://www.youtube.com/results?search_query=${encoded}#Intent;scheme=https;package=com.google.android.youtube;end`,
      };
    }
    return {
      appName: 'YouTube',
      packageName: 'com.google.android.youtube',
      intentUrl: `intent://www.youtube.com/#Intent;scheme=https;package=com.google.android.youtube;end`,
    };
  }

  if (lower.includes('whatsapp')) {
    const encoded = query ? encodeURIComponent(query) : '';
    return {
      appName: 'WhatsApp',
      searchQuery: query,
      packageName: 'com.whatsapp',
      intentUrl: query
        ? `intent://send?text=${encoded}#Intent;scheme=whatsapp;package=com.whatsapp;end`
        : `intent://send#Intent;scheme=whatsapp;package=com.whatsapp;end`,
    };
  }

  if (lower.includes('maps')) {
    const encoded = encodeURIComponent(query || '');
    return {
      appName: 'Google Maps',
      searchQuery: query,
      packageName: 'com.google.android.apps.maps',
      intentUrl: query
        ? `intent://maps.google.com/maps?q=${encoded}#Intent;scheme=https;package=com.google.android.apps.maps;end`
        : `intent://maps.google.com/#Intent;scheme=https;package=com.google.android.apps.maps;end`,
    };
  }

  if (lower.includes('spotify') && query) {
    return {
      appName: 'Spotify',
      searchQuery: query,
      packageName: 'com.spotify.music',
      intentUrl: `intent://search/${encodeURIComponent(query)}#Intent;scheme=spotify;package=com.spotify.music;end`,
    };
  }

  if (lower.includes('play store') && query) {
    return {
      appName: 'Play Store',
      searchQuery: query,
      packageName: 'com.android.vending',
      intentUrl: `intent://search?q=${encodeURIComponent(query)}#Intent;scheme=market;package=com.android.vending;end`,
    };
  }

  const matched = APP_PACKAGES.find((p) => p.match.test(lower));
  if (matched) {
    return {
      appName: matched.label,
      searchQuery: query,
      packageName: matched.pkg,
      intentUrl: `intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;package=${matched.pkg};end`,
    };
  }

  return {
    appName,
    searchQuery: query,
    intentUrl: `intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;end`,
  };
}

export function inferAppLaunchFromPlan(goal: string, steps: string[]): LaunchedAppAction | null {
  const combined = `${goal} ${steps.join(' ')}`;
  const matched = APP_PACKAGES.find((p) => p.match.test(combined));
  if (!matched) return null;

  const searchStep = steps.find((s) => /search/i.test(s)) || goal;
  const queryMatch =
    searchStep.match(/search(?:\s+(?:for|on\s+youtube(?:\s+for)?))?\s+["']?([^"'\n,.]+)["']?/i) ||
    searchStep.match(/for\s+["']?([^"'\n,.]+)["']?/i);
  const rawQuery = queryMatch?.[1]
    ?.replace(/\b(aur|and|then|tap|first|video|pe|like|karo|open|youtube)\b/gi, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  return buildNativeAppIntentUrl(matched.label, rawQuery || undefined);
}

export function triggerAndroidAppLaunch(action: LaunchedAppAction): boolean {
  if (typeof document === 'undefined') return false;
  const isAndroid = /Android/i.test(navigator.userAgent);
  if (!isAndroid) return false;
  try {
    const a = document.createElement('a');
    a.href = action.intentUrl;
    a.style.display = 'none';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    return true;
  } catch {
    return false;
  }
}
