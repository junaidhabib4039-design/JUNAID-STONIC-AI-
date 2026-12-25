import { useState } from 'react';
import { Download, Smartphone, WifiOff } from 'lucide-react';
import { usePWAInstall } from '../hooks/usePWAInstall';

export function PWAInstallButton({ compact = false }: { compact?: boolean }) {
  const { isInstallable, isInstalled, isIOS, isInIframe, install } = usePWAInstall();
  const [showGuide, setShowGuide] = useState(false);

  if (isInstalled) {
    return null;
  }

  return (
    <>
      {isInstallable ? (
        <button
          type="button"
          onClick={() => {
            void install();
          }}
          className={
            compact
              ? 'w-full min-h-[44px] px-3.5 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-[#031009] text-xs font-semibold flex items-center justify-center gap-2 transition-colors cursor-pointer'
              : 'w-full min-h-[46px] px-4 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-[#031009] text-xs font-bold flex items-center justify-center gap-2 shadow-[0_0_20px_rgba(16,185,129,0.28)] transition-colors cursor-pointer'
          }
        >
          <Download className="w-4 h-4 shrink-0" />
          <span>Install JUNAID AI App</span>
        </button>
      ) : (
        <button
          type="button"
          onClick={() => setShowGuide(true)}
          className="w-full min-h-[44px] px-3.5 rounded-xl bg-[#0D2118] hover:bg-[#132E21] border border-emerald-500/35 text-emerald-100 text-xs font-semibold flex items-center justify-center gap-2 transition-colors cursor-pointer"
        >
          <Smartphone className="w-4 h-4 text-emerald-400 shrink-0" />
          <span>{isIOS ? 'Install on iPhone / iPad' : 'Install App on Phone'}</span>
        </button>
      )}

      {showGuide && (
        <div className="fixed inset-0 z-[70] flex items-center justify-center bg-black/75 backdrop-blur-sm p-4">
          <div className="w-full max-w-sm rounded-2xl bg-[#07110C] border border-emerald-500/30 p-5 space-y-3 shadow-2xl">
            <div className="font-display text-base font-bold text-emerald-50">
              Install JUNAID AI on Your Phone
            </div>
            {isIOS ? (
              <p className="text-xs text-emerald-200/85 leading-relaxed">
                1. Open JUNAID AI directly in Safari.
                <br />
                2. Tap the <strong>Share</strong> button in Safari.
                <br />
                3. Scroll down and tap <strong>Add to Home Screen</strong>.
              </p>
            ) : (
              <div className="space-y-2 text-xs text-emerald-200/85 leading-relaxed">
                <p>
                  <strong>Option 1 — Instant Phone App (PWA):</strong>{' '}
                  {isInIframe
                    ? 'Open the app URL directly in Android Chrome (outside the preview frame), tap the 3-dot Chrome menu, and select "Install app" or "Add to Home screen".'
                    : 'Tap the 3-dot Chrome menu at top-right and select "Install app" or "Add to Home screen".'}
                </p>
                <p>
                  <strong>Option 2 — Native Android APK:</strong> Open{' '}
                  <strong>Android Project &amp; APK</strong> in the menu to download the Kotlin project ZIP and build the signed APK in Android Studio.
                </p>
              </div>
            )}
            <button
              type="button"
              onClick={() => setShowGuide(false)}
              className="w-full min-h-[42px] rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold cursor-pointer"
            >
              Got it
            </button>
          </div>
        </div>
      )}
    </>
  );
}

export function OfflineIndicator() {
  const { isOnline } = usePWAInstall();
  if (isOnline) return null;

  return (
    <div className="fixed bottom-4 left-4 z-50 flex items-center gap-2 rounded-xl bg-amber-500/95 px-3 py-1.5 text-xs font-semibold text-[#1a1200] shadow-lg">
      <WifiOff className="w-3.5 h-3.5" />
      <span>Offline Mode · Cached View Active</span>
    </div>
  );
}
