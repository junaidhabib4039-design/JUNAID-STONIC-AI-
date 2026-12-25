import { useEffect, useState } from 'react';
import { ArrowLeft, Download, PackageCheck, Server, ShieldCheck, Smartphone, Trash2, Zap } from 'lucide-react';
import { PWAInstallButton } from './PWAInstallBanner';
import type { AdaptivePreferences, SupportedLanguage } from '../types';

interface SettingsViewProps {
  preferences: AdaptivePreferences;
  onUpdatePreferences: (patch: Partial<AdaptivePreferences>) => void;
  onClearAllData: () => void;
  onBackHome: () => void;
}

export function SettingsView({
  preferences,
  onUpdatePreferences,
  onClearAllData,
  onBackHome,
}: SettingsViewProps) {
  const [voices, setVoices] = useState<string[]>([]);
  const [confirmClear, setConfirmClear] = useState(false);
  const [backendStatus, setBackendStatus] = useState<{
    ok: boolean;
    hasApiKey: boolean;
    model?: string;
  } | null>(null);
  const [zipInfo, setZipInfo] = useState<{ totalFiles: number; totalMb: string } | null>(null);

  useEffect(() => {
    fetch('/api/health')
      .then((r) => r.json())
      .then((data) => setBackendStatus(data))
      .catch(() => setBackendStatus({ ok: false, hasApiKey: false }));

    fetch('/api/android/tree')
      .then((r) => r.json())
      .then((data) => {
        const files: Array<{ size: number }> = data.files ?? [];
        const totalBytes = files.reduce((sum, f) => sum + (f.size || 0), 0);
        setZipInfo({
          totalFiles: data.totalFiles ?? files.length,
          totalMb: (totalBytes / (1024 * 1024)).toFixed(2),
        });
      })
      .catch(() => setZipInfo(null));

    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      const load = () => {
        const uniqueNames = Array.from(
          new Set(
            window.speechSynthesis
              .getVoices()
              .map((v) => v.name)
              .filter(Boolean)
          )
        );
        setVoices(uniqueNames);
      };
      load();
      window.speechSynthesis.onvoiceschanged = load;
    }
  }, []);

  return (
    <div className="flex flex-col h-full">
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A]/90 shrink-0">
        <button
          type="button"
          onClick={onBackHome}
          className="min-h-[44px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="font-display text-sm font-semibold text-emerald-50">Settings & Privacy</div>
        <div className="w-12" />
      </div>

      <div className="flex-1 overflow-y-auto p-4 space-y-4">
        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-3">
          <div className="flex items-center gap-2 text-xs font-semibold text-emerald-300">
            <Smartphone className="w-4 h-4" />
            <span>Install on Phone (PWA &amp; Android)</span>
          </div>
          <p className="text-xs text-emerald-200/80 leading-relaxed">
            Install JUNAID AI right onto your Android or iPhone home screen as a standalone app, or export the Android Studio project for APK builds.
          </p>
          <PWAInstallButton />
        </section>

        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/25 space-y-3">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-xs font-semibold text-emerald-300">
              <PackageCheck className="w-4 h-4" />
              <span>Complete Android Project ZIP</span>
            </div>
            <span className="text-[11px] font-mono-tabular text-emerald-400/90">
              {zipInfo ? `${zipInfo.totalFiles} files · ${zipInfo.totalMb} MB` : 'Ready'}
            </span>
          </div>
          <p className="text-xs text-emerald-200/80 leading-relaxed">
            Includes the full Kotlin/Compose app (Male &amp; Female voices with matching live animated characters, Brain/Heart/Health/Feeling scenes, Keystore API vault, full-response upgrades) and the GitHub Actions APK workflow (<code className="font-mono-tabular text-emerald-300">build-android-apk.yml</code>). Safely under GitHub&apos;s 25 MB upload limit.
          </p>
          <a
            href="/api/android/download"
            download="JunaidAI-Android-Project.zip"
            className="w-full min-h-[44px] px-4 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-[#031009] text-xs font-bold flex items-center justify-center gap-2 transition-colors"
          >
            <Download className="w-4 h-4" />
            <span>Download Complete ZIP (GitHub Ready)</span>
          </a>
        </section>

        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-3">
          <div className="flex items-center gap-2 text-xs font-semibold text-emerald-300">
            <Server className="w-4 h-4" />
            <span>Backend Engine & Speed</span>
          </div>

          <div className="p-3 rounded-xl bg-[#060E0A] border border-emerald-500/15 space-y-1 text-xs">
            <div className="flex items-center justify-between">
              <span className="text-emerald-200/80">Server Proxy</span>
              <span className={backendStatus?.ok ? 'text-emerald-400 font-semibold' : 'text-amber-300'}>
                {backendStatus === null ? 'Checking…' : backendStatus.ok ? 'Connected' : 'Offline'}
              </span>
            </div>
            <div className="flex items-center justify-between">
              <span className="text-emerald-200/80">Server Secret Key</span>
              <span className={backendStatus?.hasApiKey ? 'text-emerald-400 font-semibold' : 'text-rose-300'}>
                {backendStatus === null
                  ? 'Checking…'
                  : backendStatus.hasApiKey
                  ? 'Configured (Secrets)'
                  : 'Missing in Secrets'}
              </span>
            </div>
            <p className="text-[11px] text-emerald-300/70 pt-1">
              Web requests run through the Express backend. Native Android APK supports both your own Gemini API key and this backend URL in the Android Settings screen.
            </p>
          </div>

          <div>
            <label className="flex items-center gap-1.5 text-xs text-emerald-200/80 mb-1">
              <Zap className="w-3.5 h-3.5 text-emerald-400" />
              <span>Response Speed</span>
            </label>
            <select
              value={preferences.responseSpeed || 'fast'}
              onChange={(e) =>
                onUpdatePreferences({ responseSpeed: e.target.value as 'fast' | 'balanced' | 'deep' })
              }
              className="w-full min-h-[42px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-sm text-emerald-50"
            >
              <option value="fast">Fast (Low Latency · Instant Answers)</option>
              <option value="balanced">Balanced</option>
              <option value="deep">Deep Reasoning</option>
            </select>
          </div>

          <div>
            <label className="block text-xs text-emerald-200/80 mb-1">Answer Length</label>
            <select
              value={preferences.responseLength}
              onChange={(e) =>
                onUpdatePreferences({ responseLength: e.target.value as 'concise' | 'balanced' | 'detailed' })
              }
              className="w-full min-h-[42px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-sm text-emerald-50"
            >
              <option value="concise">Concise (Fastest)</option>
              <option value="balanced">Balanced</option>
              <option value="detailed">Detailed</option>
            </select>
          </div>
        </section>

        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-3">
          <div className="text-xs font-semibold text-emerald-300">Voice & Language</div>

          <div>
            <label className="block text-xs text-emerald-200/80 mb-1">Language</label>
            <select
              value={preferences.preferredLanguage}
              onChange={(e) => onUpdatePreferences({ preferredLanguage: e.target.value as SupportedLanguage })}
              className="w-full min-h-[42px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-sm text-emerald-50"
            >
              {(['Auto', 'Hinglish', 'Hindi', 'English', 'Urdu', 'Arabic'] as SupportedLanguage[]).map((l) => (
                <option key={l} value={l}>
                  {l}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs text-emerald-200/80 mb-1">
              Speech Speed ({preferences.voiceSpeed.toFixed(2)}x)
            </label>
            <input
              type="range"
              min="0.75"
              max="1.4"
              step="0.05"
              value={preferences.voiceSpeed}
              onChange={(e) => onUpdatePreferences({ voiceSpeed: Number(e.target.value) })}
              className="w-full accent-emerald-500"
            />
          </div>

          {voices.length > 0 && (
            <div>
              <label className="block text-xs text-emerald-200/80 mb-1">Fallback System Voice</label>
              <select
                value={preferences.voiceName}
                onChange={(e) => onUpdatePreferences({ voiceName: e.target.value })}
                className="w-full min-h-[42px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
              >
                <option value="">Default System Voice</option>
                {voices.map((v, idx) => (
                  <option key={`${v}-${idx}`} value={v}>
                    {v}
                  </option>
                ))}
              </select>
            </div>
          )}
        </section>

        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-3">
          <div className="text-xs font-semibold text-emerald-300">Proactive & Quiet Hours</div>
          <label className="flex items-center justify-between text-xs text-emerald-100 cursor-pointer">
            <span>Respect Quiet Hours</span>
            <input
              type="checkbox"
              checked={preferences.quietHoursEnabled}
              onChange={(e) => onUpdatePreferences({ quietHoursEnabled: e.target.checked })}
              className="accent-emerald-500 w-4 h-4"
            />
          </label>
          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-[11px] text-emerald-300/75 mb-1">Start</label>
              <input
                type="time"
                value={preferences.quietStart}
                onChange={(e) => onUpdatePreferences({ quietStart: e.target.value })}
                className="w-full min-h-[40px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-2.5 text-xs text-emerald-50"
              />
            </div>
            <div>
              <label className="block text-[11px] text-emerald-300/75 mb-1">End</label>
              <input
                type="time"
                value={preferences.quietEnd}
                onChange={(e) => onUpdatePreferences({ quietEnd: e.target.value })}
                className="w-full min-h-[40px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-2.5 text-xs text-emerald-50"
              />
            </div>
          </div>
          <div>
            <label className="block text-xs text-emerald-200/80 mb-1">Proactive Frequency</label>
            <select
              value={preferences.proactiveFrequency}
              onChange={(e) =>
                onUpdatePreferences({ proactiveFrequency: e.target.value as 'off' | 'low' | 'balanced' })
              }
              className="w-full min-h-[42px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
            >
              <option value="off">Off</option>
              <option value="low">Low</option>
              <option value="balanced">Balanced</option>
            </select>
          </div>
        </section>

        <section className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-3">
          <div className="flex items-center gap-2 text-xs font-semibold text-emerald-300">
            <ShieldCheck className="w-4 h-4" />
            <span>Privacy & Local Data</span>
          </div>
          <p className="text-xs text-emerald-200/75 leading-relaxed">
            Passwords, OTPs, and PINs are blocked from conversational memory. Vision Presence only runs with an active on-screen camera indicator when you explicitly enable it.
          </p>
          {!confirmClear ? (
            <button
              type="button"
              onClick={() => setConfirmClear(true)}
              className="w-full min-h-[42px] rounded-xl bg-rose-950/60 border border-rose-500/35 text-xs text-rose-100 font-medium flex items-center justify-center gap-2 cursor-pointer"
            >
              <Trash2 className="w-4 h-4" />
              <span>Clear Local Memories & History</span>
            </button>
          ) : (
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => {
                  onClearAllData();
                  setConfirmClear(false);
                }}
                className="flex-1 min-h-[42px] rounded-xl bg-rose-600 text-white text-xs font-semibold cursor-pointer"
              >
                Confirm Erase
              </button>
              <button
                type="button"
                onClick={() => setConfirmClear(false)}
                className="min-h-[42px] px-4 rounded-xl bg-[#060E0A] border border-emerald-500/20 text-xs text-emerald-200 cursor-pointer"
              >
                Cancel
              </button>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
