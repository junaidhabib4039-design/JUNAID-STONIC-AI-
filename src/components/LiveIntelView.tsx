import { useCallback, useEffect, useState } from 'react';
import {
  ArrowLeft,
  CloudSun,
  ExternalLink,
  Globe,
  MessageSquare,
  RefreshCw,
  Search,
  TrendingUp,
} from 'lucide-react';

interface HeadlineItem {
  title: string;
  link: string;
  source: string;
  pubDate: string;
  category: string;
}

interface WeatherData {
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

interface MarketData {
  bitcoinUsd?: number;
  bitcoinInr?: number;
  bitcoinChange24h?: number;
  ethereumUsd?: number;
  ethereumInr?: number;
  usdToInr?: number;
  usdToAed?: number;
  usdToSar?: number;
  usdToPkr?: number;
  updatedAt: string;
}

interface LiveIntelResponse {
  updatedAt: string;
  category: string;
  query: string | null;
  headlines: HeadlineItem[];
  weather: WeatherData | null;
  weatherError?: string | null;
  markets: MarketData | null;
}

interface LiveIntelViewProps {
  onAskAssistant: (prompt: string) => void;
  onBackHome: () => void;
}

const CATEGORIES = [
  { id: 'top', label: 'India & Top' },
  { id: 'hindi', label: 'Hindi News' },
  { id: 'world', label: 'World' },
  { id: 'tech', label: 'Tech & AI' },
  { id: 'sports', label: 'Cricket & Sports' },
  { id: 'business', label: 'Markets' },
] as const;

export function LiveIntelView({ onAskAssistant, onBackHome }: LiveIntelViewProps) {
  const [category, setCategory] = useState<string>('top');
  const [searchInput, setSearchInput] = useState('');
  const [activeQuery, setActiveQuery] = useState('');
  const [cityInput, setCityInput] = useState('New Delhi');
  const [city, setCity] = useState('New Delhi');
  const [data, setData] = useState<LiveIntelResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadIntel = useCallback(
    async (opts?: { force?: boolean; nextCategory?: string; nextQuery?: string; nextCity?: string }) => {
      const targetCat = opts?.nextCategory ?? category;
      const targetQuery = opts?.nextQuery !== undefined ? opts.nextQuery : activeQuery;
      const targetCity = opts?.nextCity ?? city;

      setLoading(true);
      setError(null);
      try {
        const params = new URLSearchParams({
          category: targetCat,
          city: targetCity,
        });
        if (targetQuery.trim()) params.set('q', targetQuery.trim());
        if (opts?.force) params.set('refresh', '1');

        const res = await fetch(`/api/live-intel?${params.toString()}`);
        const json = (await res.json()) as LiveIntelResponse & { message?: string };
        if (!res.ok) throw new Error(json.message || 'Unable to load live feed.');
        setData(json);
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Unable to reach live world sources.');
      } finally {
        setLoading(false);
      }
    },
    [activeQuery, category, city]
  );

  useEffect(() => {
    void loadIntel();
    const timer = setInterval(() => {
      void loadIntel();
    }, 120_000);
    return () => clearInterval(timer);
  }, [loadIntel]);

  const submitSearch = (e: React.FormEvent) => {
    e.preventDefault();
    const q = searchInput.trim();
    setActiveQuery(q);
    void loadIntel({ force: true, nextQuery: q });
  };

  const submitCity = (e: React.FormEvent) => {
    e.preventDefault();
    const next = cityInput.trim() || 'New Delhi';
    setCity(next);
    void loadIntel({ force: true, nextCity: next });
  };

  return (
    <div className="flex flex-col h-full">
      {/* Header */}
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A]/90 shrink-0">
        <button
          type="button"
          onClick={onBackHome}
          className="min-h-[44px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="text-center">
          <div className="font-display text-sm font-semibold text-emerald-50 flex items-center gap-1.5 justify-center">
            <Globe className="w-3.5 h-3.5 text-emerald-400" />
            <span>Live World Intel</span>
          </div>
          <div className="text-[10px] text-emerald-400/75 font-mono-tabular">
            {data?.updatedAt
              ? `Auto-synced · ${new Date(data.updatedAt).toLocaleTimeString([], {
                  hour: '2-digit',
                  minute: '2-digit',
                })}`
              : 'Syncing live sources…'}
          </div>
        </div>

        <button
          type="button"
          onClick={() => void loadIntel({ force: true })}
          disabled={loading}
          aria-label="Refresh Live World Intel"
          className="min-h-[40px] min-w-[40px] rounded-xl bg-[#0B1510] border border-emerald-500/25 text-emerald-300 flex items-center justify-center cursor-pointer"
        >
          <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
        </button>
      </div>

      <div className="flex-1 overflow-y-auto p-4 space-y-4">
        {error && (
          <div className="p-3 rounded-xl bg-rose-950/50 border border-rose-500/35 text-xs text-rose-100">
            {error}
          </div>
        )}

        {/* Live Weather + Markets Row */}
        <div className="grid grid-cols-1 gap-3">
          {/* Weather Card */}
          <div className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2.5">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-xs font-semibold text-emerald-200">
                <CloudSun className="w-4 h-4 text-emerald-400" />
                <span>
                  {data?.weather
                    ? `${data.weather.city}${data.weather.country ? `, ${data.weather.country}` : ''}`
                    : city}
                </span>
              </div>
              {data?.weather && (
                <span className="text-lg font-display font-bold text-emerald-300 font-mono-tabular">
                  {data.weather.temperatureC}°C
                </span>
              )}
            </div>

            {data?.weather ? (
              <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-emerald-300/80">
                <span>
                  {data.weather.condition} · Feels {data.weather.feelsLikeC}°C
                </span>
                <span className="font-mono-tabular">
                  Humidity {data.weather.humidityPct}% · Wind {data.weather.windKmh} km/h
                </span>
              </div>
            ) : (
              <p className="text-[11px] text-emerald-400/70">
                {data?.weatherError || 'Loading live weather…'}
              </p>
            )}

            <form onSubmit={submitCity} className="flex gap-2">
              <input
                type="text"
                value={cityInput}
                onChange={(e) => setCityInput(e.target.value)}
                placeholder="Change city (e.g. Mumbai, Dubai)"
                className="flex-1 min-h-[36px] rounded-xl bg-[#060E0A] border border-emerald-500/20 px-3 text-xs text-emerald-50 placeholder:text-emerald-500/50 focus:outline-none focus:border-emerald-400"
              />
              <button
                type="submit"
                className="min-h-[36px] px-3 rounded-xl bg-emerald-500/20 border border-emerald-400/35 text-xs text-emerald-200 font-medium cursor-pointer"
              >
                Update
              </button>
            </form>
          </div>

          {/* Markets & Forex Ticker */}
          {data?.markets && (
            <div className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2">
              <div className="flex items-center justify-between text-xs font-semibold text-emerald-200">
                <span className="flex items-center gap-1.5">
                  <TrendingUp className="w-4 h-4 text-emerald-400" />
                  Live Markets &amp; Currency
                </span>
                <button
                  type="button"
                  onClick={() =>
                    onAskAssistant(
                      'Boss ko aaj ke live Bitcoin, Ethereum aur Dollar-Rupee rates ke baare mein brief kijiye.'
                    )
                  }
                  className="text-[11px] text-emerald-300 hover:underline cursor-pointer"
                >
                  Ask JUNAID AI
                </button>
              </div>
              <div className="grid grid-cols-2 gap-2 text-xs">
                {data.markets.bitcoinInr && (
                  <div className="p-2.5 rounded-xl bg-[#060E0A] border border-emerald-500/15">
                    <div className="text-[10px] text-emerald-400/75">Bitcoin (BTC)</div>
                    <div className="font-mono-tabular font-semibold text-emerald-100">
                      ₹{Math.round(data.markets.bitcoinInr).toLocaleString()}
                    </div>
                    <div className="text-[10px] text-emerald-300/80 font-mono-tabular">
                      ${data.markets.bitcoinUsd?.toLocaleString()}{' '}
                      {typeof data.markets.bitcoinChange24h === 'number' &&
                        `(${data.markets.bitcoinChange24h >= 0 ? '+' : ''}${data.markets.bitcoinChange24h.toFixed(1)}%)`}
                    </div>
                  </div>
                )}
                {data.markets.usdToInr && (
                  <div className="p-2.5 rounded-xl bg-[#060E0A] border border-emerald-500/15">
                    <div className="text-[10px] text-emerald-400/75">Forex Live (1 USD)</div>
                    <div className="font-mono-tabular font-semibold text-emerald-100">
                      ₹{data.markets.usdToInr.toFixed(2)} INR
                    </div>
                    <div className="text-[10px] text-emerald-300/80 font-mono-tabular">
                      {data.markets.usdToAed ? `${data.markets.usdToAed.toFixed(2)} AED · ` : ''}
                      {data.markets.usdToSar ? `${data.markets.usdToSar.toFixed(2)} SAR` : ''}
                    </div>
                  </div>
                )}
              </div>
            </div>
          )}
        </div>

        {/* Live Topic / Breaking Search */}
        <form onSubmit={submitSearch} className="flex gap-2">
          <input
            type="text"
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
            placeholder="Search live news, cricket, AI, politics…"
            className="flex-1 min-h-[42px] rounded-xl bg-[#0B1510] border border-emerald-500/25 px-3 text-xs text-emerald-50 placeholder:text-emerald-500/50 focus:outline-none focus:border-emerald-400"
          />
          <button
            type="submit"
            className="min-h-[42px] px-3.5 rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center gap-1.5 cursor-pointer"
          >
            <Search className="w-3.5 h-3.5" />
            <span>Search</span>
          </button>
        </form>

        {/* Category Filter Tabs */}
        <div className="flex items-center gap-1.5 overflow-x-auto pb-1">
          {CATEGORIES.map((cat) => {
            const active = !activeQuery && category === cat.id;
            return (
              <button
                key={cat.id}
                type="button"
                onClick={() => {
                  setActiveQuery('');
                  setSearchInput('');
                  setCategory(cat.id);
                  void loadIntel({ nextCategory: cat.id, nextQuery: '' });
                }}
                className={`px-3 py-2 rounded-xl text-xs font-medium whitespace-nowrap border transition-colors cursor-pointer ${
                  active
                    ? 'bg-emerald-500 text-[#031009] border-emerald-400 font-semibold'
                    : 'bg-[#0B1510] text-emerald-200 border-emerald-500/20 hover:border-emerald-400/45'
                }`}
              >
                {cat.label}
              </button>
            );
          })}
        </div>

        {/* Live Headlines */}
        <div className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-xs font-semibold uppercase tracking-wider text-emerald-300">
              {activeQuery ? `Live Results: "${activeQuery}"` : 'Breaking Live Headlines'}
            </h2>
            <button
              type="button"
              onClick={() =>
                onAskAssistant(
                  activeQuery
                    ? `"${activeQuery}" ke baare mein aaj ki taza khabrein aur poori detail tehzeeb ke saath batayiye.`
                    : 'Aaj ki sabse important breaking news headlines summary mein sunayiye.'
                )
              }
              className="text-xs text-emerald-300 hover:underline flex items-center gap-1 cursor-pointer"
            >
              <MessageSquare className="w-3.5 h-3.5" />
              <span>Full AI Briefing</span>
            </button>
          </div>

          {loading && !data ? (
            <p className="text-xs text-emerald-400/75 py-4 text-center">Loading live world news…</p>
          ) : (data?.headlines ?? []).length === 0 ? (
            <p className="text-xs text-emerald-400/70 py-4 text-center">No headlines found for this topic.</p>
          ) : (
            (data?.headlines ?? []).map((item, idx) => (
              <div
                key={`${item.link}-${idx}`}
                className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/15 space-y-2"
              >
                <div className="flex items-center justify-between gap-2 text-[10px] text-emerald-400/80">
                  <span className="font-semibold text-emerald-300 truncate">{item.source}</span>
                  <span className="font-mono-tabular shrink-0">
                    {new Date(item.pubDate).toLocaleTimeString([], {
                      hour: '2-digit',
                      minute: '2-digit',
                    })}
                  </span>
                </div>
                <p className="text-xs text-emerald-50 leading-relaxed font-medium">{item.title}</p>
                <div className="flex items-center justify-between gap-2 pt-1">
                  <a
                    href={item.link}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="text-[11px] text-emerald-400 hover:underline flex items-center gap-1"
                  >
                    <ExternalLink className="w-3 h-3" />
                    <span>Read Source</span>
                  </a>
                  <button
                    type="button"
                    onClick={() =>
                      onAskAssistant(
                        `Is live news ke baare mein detail mein batayiye: "${item.title}" (${item.source})`
                      )
                    }
                    className="px-2.5 py-1 rounded-lg bg-[#060E0A] border border-emerald-500/25 text-[11px] text-emerald-200 hover:border-emerald-400/50 cursor-pointer"
                  >
                    Explain in AI
                  </button>
                </div>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
}
