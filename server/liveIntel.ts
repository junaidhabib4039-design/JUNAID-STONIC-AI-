export interface NewsHeadline {
  title: string;
  link: string;
  source: string;
  pubDate: string;
  category: string;
}

export interface WeatherSnapshot {
  city: string;
  country?: string;
  temperatureC: number;
  feelsLikeC: number;
  humidityPct: number;
  windKmh: number;
  condition: string;
  highC?: number;
  lowC?: number;
  updatedAt: string;
}

export interface MarketSnapshot {
  bitcoinUsd?: number;
  bitcoinInr?: number;
  bitcoinChange24h?: number;
  ethereumUsd?: number;
  ethereumInr?: number;
  ethereumChange24h?: number;
  solanaUsd?: number;
  solanaInr?: number;
  usdToInr?: number;
  usdToAed?: number;
  usdToSar?: number;
  usdToGbp?: number;
  usdToEur?: number;
  usdToPkr?: number;
  updatedAt: string;
}

export interface LiveKnowledgeResult {
  query: string;
  summary?: string;
  wikiTitle?: string;
  wikiUrl?: string;
  newsItems: NewsHeadline[];
}

export type NewsCategory = 'top' | 'world' | 'tech' | 'sports' | 'business' | 'hindi';

const NEWS_FEED_URLS: Record<NewsCategory, string> = {
  top: 'https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en',
  world: 'https://news.google.com/rss/headlines/section/topic/WORLD?hl=en-IN&gl=IN&ceid=IN:en',
  tech: 'https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-IN&gl=IN&ceid=IN:en',
  sports: 'https://news.google.com/rss/headlines/section/topic/SPORTS?hl=en-IN&gl=IN&ceid=IN:en',
  business: 'https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=en-IN&gl=IN&ceid=IN:en',
  hindi: 'https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi',
};

function decodeXmlEntities(raw: string): string {
  return raw
    .replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&apos;/g, "'")
    .replace(/<[^>]+>/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function extractTag(block: string, tag: string): string {
  const re = new RegExp(`<${tag}(?:\\s[^>]*)?>([\\s\\S]*?)<\\/${tag}>`, 'i');
  const match = block.match(re);
  return match ? decodeXmlEntities(match[1]) : '';
}

function parseGoogleNewsRss(xml: string, category: string, limit = 10): NewsHeadline[] {
  const items: NewsHeadline[] = [];
  const itemMatches = xml.match(/<item>[\s\S]*?<\/item>/gi) ?? [];
  for (const itemXml of itemMatches) {
    if (items.length >= limit) break;
    const rawTitle = extractTag(itemXml, 'title');
    const link = extractTag(itemXml, 'link');
    const pubDate = extractTag(itemXml, 'pubDate');
    const sourceTag = extractTag(itemXml, 'source');

    if (!rawTitle || !link) continue;
    let title = rawTitle;
    let source = sourceTag;
    const sepIdx = rawTitle.lastIndexOf(' - ');
    if (sepIdx > 12) {
      title = rawTitle.slice(0, sepIdx).trim();
      if (!source) source = rawTitle.slice(sepIdx + 3).trim();
    }

    items.push({
      title,
      link,
      source: source || 'Google News',
      pubDate: pubDate || new Date().toUTCString(),
      category,
    });
  }
  return items;
}

function wmoToCondition(code: number): string {
  if (code === 0) return 'Clear Sky';
  if (code <= 3) return 'Partly Cloudy';
  if (code === 45 || code === 48) return 'Foggy / Misty';
  if (code <= 57) return 'Light Drizzle';
  if (code <= 67) return 'Rain';
  if (code <= 77) return 'Snow';
  if (code <= 82) return 'Rain Showers';
  if (code >= 95) return 'Thunderstorm';
  return 'Variable Clouds';
}

interface CacheBucket<T> {
  value: T;
  expiresAt: number;
}

const newsCache = new Map<string, CacheBucket<NewsHeadline[]>>();
const weatherCache = new Map<string, CacheBucket<WeatherSnapshot>>();
let marketCache: CacheBucket<MarketSnapshot> | null = null;
let lastPulseUpdatedAt = '';
let autoRefreshTimer: ReturnType<typeof setInterval> | null = null;

const TTL_NEWS_MS = 4 * 60 * 1000; // 4 minutes
const TTL_WEATHER_MS = 10 * 60 * 1000;
const TTL_MARKET_MS = 3 * 60 * 1000;

export async function fetchLiveNews(options?: {
  category?: string;
  query?: string;
  language?: string;
  limit?: number;
  forceRefresh?: boolean;
}): Promise<NewsHeadline[]> {
  const categoryRaw = (options?.category || 'top').toLowerCase() as NewsCategory;
  const query = (options?.query || '').trim();
  const limit = Math.min(Math.max(options?.limit ?? 8, 1), 20);
  const isHindi =
    categoryRaw === 'hindi' ||
    (options?.language || '').toLowerCase() === 'hindi';

  const cacheKey = query
    ? `q:${isHindi ? 'hi' : 'en'}:${query.toLowerCase()}`
    : `cat:${categoryRaw}`;

  const cached = newsCache.get(cacheKey);
  if (!options?.forceRefresh && cached && cached.expiresAt > Date.now()) {
    return cached.value.slice(0, limit);
  }

  let url: string;
  if (query) {
    const hl = isHindi ? 'hi&gl=IN&ceid=IN:hi' : 'en-IN&gl=IN&ceid=IN:en';
    url = `https://news.google.com/rss/search?q=${encodeURIComponent(query)}&hl=${hl}`;
  } else {
    url = NEWS_FEED_URLS[categoryRaw] ?? NEWS_FEED_URLS.top;
  }

  const res = await fetch(url, {
    signal: AbortSignal.timeout(6500),
    headers: { 'User-Agent': 'Mozilla/5.0 JunaidAI-LiveIntel/1.0' },
  });
  if (!res.ok) {
    if (cached) return cached.value.slice(0, limit);
    throw new Error(`News feed returned HTTP ${res.status}`);
  }
  const xml = await res.text();
  const parsed = parseGoogleNewsRss(xml, query ? `search:${query}` : categoryRaw, 20);
  newsCache.set(cacheKey, { value: parsed, expiresAt: Date.now() + TTL_NEWS_MS });
  lastPulseUpdatedAt = new Date().toISOString();
  return parsed.slice(0, limit);
}

export async function fetchLiveWeather(cityRaw = 'New Delhi', forceRefresh = false): Promise<WeatherSnapshot> {
  const city = cityRaw.trim() || 'New Delhi';
  const key = city.toLowerCase();
  const cached = weatherCache.get(key);
  if (!forceRefresh && cached && cached.expiresAt > Date.now()) {
    return cached.value;
  }

  const geoRes = await fetch(
    `https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(city)}&count=1&language=en&format=json`,
    { signal: AbortSignal.timeout(5000) }
  );
  if (!geoRes.ok) throw new Error(`Geocoding error (${geoRes.status})`);
  const geoJson = (await geoRes.json()) as {
    results?: Array<{ name: string; country?: string; latitude: number; longitude: number }>;
  };
  const place = geoJson.results?.[0];
  if (!place) {
    throw new Error(`Could not find weather coordinates for "${city}".`);
  }

  const wxRes = await fetch(
    `https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1`,
    { signal: AbortSignal.timeout(5000) }
  );
  if (!wxRes.ok) throw new Error(`Weather API error (${wxRes.status})`);
  const wxJson = (await wxRes.json()) as {
    current?: {
      temperature_2m?: number;
      relative_humidity_2m?: number;
      apparent_temperature?: number;
      weather_code?: number;
      wind_speed_10m?: number;
    };
    daily?: {
      temperature_2m_max?: number[];
      temperature_2m_min?: number[];
    };
  };

  const cur = wxJson.current ?? {};
  const snapshot: WeatherSnapshot = {
    city: place.name,
    country: place.country,
    temperatureC: Math.round((cur.temperature_2m ?? 0) * 10) / 10,
    feelsLikeC: Math.round((cur.apparent_temperature ?? cur.temperature_2m ?? 0) * 10) / 10,
    humidityPct: Math.round(cur.relative_humidity_2m ?? 0),
    windKmh: Math.round((cur.wind_speed_10m ?? 0) * 10) / 10,
    condition: wmoToCondition(cur.weather_code ?? 0),
    highC: wxJson.daily?.temperature_2m_max?.[0],
    lowC: wxJson.daily?.temperature_2m_min?.[0],
    updatedAt: new Date().toISOString(),
  };
  weatherCache.set(key, { value: snapshot, expiresAt: Date.now() + TTL_WEATHER_MS });
  return snapshot;
}

export async function fetchLiveMarkets(forceRefresh = false): Promise<MarketSnapshot> {
  if (!forceRefresh && marketCache && marketCache.expiresAt > Date.now()) {
    return marketCache.value;
  }

  const snapshot: MarketSnapshot = { updatedAt: new Date().toISOString() };

  const [cryptoRes, fxRes] = await Promise.allSettled([
    fetch(
      'https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum,solana&vs_currencies=inr,usd&include_24hr_change=true',
      { signal: AbortSignal.timeout(5000), headers: { 'User-Agent': 'JunaidAI/1.0' } }
    ),
    fetch('https://open.er-api.com/v6/latest/USD', {
      signal: AbortSignal.timeout(5000),
      headers: { 'User-Agent': 'JunaidAI/1.0' },
    }),
  ]);

  if (cryptoRes.status === 'fulfilled' && cryptoRes.value.ok) {
    const c = (await cryptoRes.value.json()) as Record<string, any>;
    snapshot.bitcoinUsd = c.bitcoin?.usd;
    snapshot.bitcoinInr = c.bitcoin?.inr;
    snapshot.bitcoinChange24h = c.bitcoin?.usd_24h_change;
    snapshot.ethereumUsd = c.ethereum?.usd;
    snapshot.ethereumInr = c.ethereum?.inr;
    snapshot.ethereumChange24h = c.ethereum?.usd_24h_change;
    snapshot.solanaUsd = c.solana?.usd;
    snapshot.solanaInr = c.solana?.inr;
  }

  if (fxRes.status === 'fulfilled' && fxRes.value.ok) {
    const fx = (await fxRes.value.json()) as { rates?: Record<string, number> };
    const r = fx.rates ?? {};
    snapshot.usdToInr = r.INR;
    snapshot.usdToAed = r.AED;
    snapshot.usdToSar = r.SAR;
    snapshot.usdToGbp = r.GBP;
    snapshot.usdToEur = r.EUR;
    snapshot.usdToPkr = r.PKR;
  }

  marketCache = { value: snapshot, expiresAt: Date.now() + TTL_MARKET_MS };
  return snapshot;
}

export async function fetchLiveKnowledge(queryRaw: string): Promise<LiveKnowledgeResult> {
  const query = queryRaw.trim();
  if (!query) return { query, newsItems: [] };

  const [wikiSearchRes, newsRes] = await Promise.allSettled([
    fetch(
      `https://en.wikipedia.org/w/api.php?action=opensearch&search=${encodeURIComponent(query)}&limit=1&namespace=0&format=json`,
      { signal: AbortSignal.timeout(4500), headers: { 'User-Agent': 'JunaidAI/1.0' } }
    ),
    fetchLiveNews({ query, limit: 5 }),
  ]);

  let wikiTitle: string | undefined;
  let wikiUrl: string | undefined;
  let summary: string | undefined;

  if (wikiSearchRes.status === 'fulfilled' && wikiSearchRes.value.ok) {
    const open = (await wikiSearchRes.value.json()) as [string, string[], string[], string[]];
    wikiTitle = open?.[1]?.[0];
    wikiUrl = open?.[3]?.[0];
    if (wikiTitle) {
      try {
        const sumRes = await fetch(
          `https://en.wikipedia.org/api/rest_v1/page/summary/${encodeURIComponent(wikiTitle)}`,
          { signal: AbortSignal.timeout(4500), headers: { 'User-Agent': 'JunaidAI/1.0' } }
        );
        if (sumRes.ok) {
          const sumJson = (await sumRes.json()) as { extract?: string; content_urls?: { desktop?: { page?: string } } };
          summary = sumJson.extract;
          wikiUrl = sumJson.content_urls?.desktop?.page || wikiUrl;
        }
      } catch {
        // ignore summary error
      }
    }
  }

  return {
    query,
    summary,
    wikiTitle,
    wikiUrl,
    newsItems: newsRes.status === 'fulfilled' ? newsRes.value : [],
  };
}

export async function refreshLivePulse(): Promise<void> {
  await Promise.allSettled([
    fetchLiveNews({ category: 'top', limit: 10, forceRefresh: true }),
    fetchLiveNews({ category: 'world', limit: 6, forceRefresh: true }),
    fetchLiveNews({ category: 'hindi', limit: 6, forceRefresh: true }),
    fetchLiveMarkets(true),
    fetchLiveWeather('New Delhi', true),
  ]);
  lastPulseUpdatedAt = new Date().toISOString();
}

export function startLiveIntelAutoSync(): void {
  if (autoRefreshTimer) return;
  void refreshLivePulse().catch(() => {});
  autoRefreshTimer = setInterval(() => {
    void refreshLivePulse().catch(() => {});
  }, 5 * 60 * 1000);
}

export function getCachedPulseSummary(): string {
  const parts: string[] = [];
  const topNews = newsCache.get('cat:top')?.value?.slice(0, 5) ?? [];
  if (topNews.length > 0) {
    parts.push(
      'Latest Auto-Synced Breaking Headlines:\n' +
        topNews.map((n, i) => `${i + 1}. ${n.title} (${n.source})`).join('\n')
    );
  }
  const wx = weatherCache.get('new delhi')?.value;
  if (wx) {
    parts.push(
      `Cached Default Weather (${wx.city}): ${wx.temperatureC}°C, ${wx.condition}, Humidity ${wx.humidityPct}%`
    );
  }
  const mk = marketCache?.value;
  if (mk) {
    const bits: string[] = [];
    if (mk.bitcoinUsd) bits.push(`BTC $${mk.bitcoinUsd.toLocaleString()} (₹${mk.bitcoinInr?.toLocaleString() ?? ''})`);
    if (mk.usdToInr) bits.push(`1 USD = ₹${mk.usdToInr.toFixed(2)}`);
    if (bits.length > 0) parts.push(`Live Market Snapshot: ${bits.join(' | ')}`);
  }
  if (parts.length === 0) return '';
  return `Auto-Refreshed Live World Pulse (as of ${lastPulseUpdatedAt || new Date().toISOString()}):\n${parts.join('\n')}`;
}
