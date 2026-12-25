import { useEffect, useState } from 'react';
import { ArrowLeft, Download, FileCode2, FolderTree, Smartphone } from 'lucide-react';
import { PWAInstallButton } from './PWAInstallBanner';

interface AndroidFileEntry {
  path: string;
  size: number;
}

interface AndroidProjectExplorerProps {
  onBackHome?: () => void;
  embedded?: boolean;
}

export function AndroidProjectExplorer({ onBackHome, embedded = false }: AndroidProjectExplorerProps) {
  const [files, setFiles] = useState<AndroidFileEntry[]>([]);
  const [selectedPath, setSelectedPath] = useState<string>('');
  const [fileContent, setFileContent] = useState<string>('');
  const [loadingTree, setLoadingTree] = useState(true);
  const [loadingFile, setLoadingFile] = useState(false);

  useEffect(() => {
    fetch('/api/android/tree')
      .then((r) => r.json())
      .then((data) => {
        const list: AndroidFileEntry[] = data.files ?? [];
        setFiles(list);
        const preferred =
          list.find((f) => f.path.endsWith('HomeScreen.kt')) ??
          list.find((f) => f.path.endsWith('AndroidManifest.xml')) ??
          list[0];
        if (preferred) {
          setSelectedPath(preferred.path);
        }
      })
      .catch(() => {})
      .finally(() => setLoadingTree(false));
  }, []);

  useEffect(() => {
    if (!selectedPath) return;
    setLoadingFile(true);
    fetch(`/api/android/file?path=${encodeURIComponent(selectedPath)}`)
      .then((r) => r.json())
      .then((data) => setFileContent(data.content ?? ''))
      .catch(() => setFileContent('// Unable to read file.'))
      .finally(() => setLoadingFile(false));
  }, [selectedPath]);

  return (
    <div className="flex flex-col h-full bg-[#050B08] text-emerald-50">
      <div className="flex items-center justify-between gap-3 px-4 py-3 border-b border-emerald-500/15 bg-[#060E0A] shrink-0">
        <div className="flex items-center gap-2.5 min-w-0">
          {!embedded && onBackHome && (
            <button
              type="button"
              onClick={onBackHome}
              className="min-h-[40px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer shrink-0"
            >
              <ArrowLeft className="w-4 h-4" />
              <span>Home</span>
            </button>
          )}
          <Smartphone className="w-4 h-4 text-emerald-400 shrink-0" />
          <div className="min-w-0">
            <div className="font-display text-sm font-semibold truncate">
              Native Android Project (Kotlin · Compose · API 29+)
            </div>
            <div className="text-[11px] text-emerald-400/80 font-mono-tabular">
              {files.length} source files · Realme 5s (4GB RAM) tuned
            </div>
          </div>
        </div>

        <a
          href="/api/android/download"
          download="JunaidAI-Android-Project.zip"
          className="min-h-[40px] px-3.5 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-[#031009] text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap shrink-0 transition-colors"
        >
          <Download className="w-3.5 h-3.5" />
          <span>Download Android ZIP</span>
        </a>
      </div>

      {/* Honest build & instant install note */}
      <div className="px-4 py-2.5 bg-[#091510] border-b border-emerald-500/15 text-xs text-emerald-200/85 leading-relaxed shrink-0 space-y-2">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
          <span>
            <strong>Install right now on your phone:</strong> Install as a standalone Web App (PWA) directly in Chrome, OR download the ZIP and run{' '}
            <code className="font-mono-tabular text-emerald-300">./gradlew assembleDebug</code> in Android Studio for the native <code className="font-mono-tabular text-emerald-300">.apk</code>.
          </span>
          <div className="sm:w-52 shrink-0">
            <PWAInstallButton compact />
          </div>
        </div>
      </div>

      <div className="flex-1 min-h-0 flex flex-col md:flex-row">
        {/* File List */}
        <div className="md:w-72 border-b md:border-b-0 md:border-r border-emerald-500/15 overflow-y-auto max-h-48 md:max-h-none p-2 space-y-0.5 bg-[#040806]">
          <div className="px-2 py-1.5 text-[11px] font-medium text-emerald-400/80 flex items-center gap-1.5">
            <FolderTree className="w-3.5 h-3.5" />
            <span>android-app/</span>
          </div>
          {loadingTree ? (
            <div className="px-3 py-4 text-xs text-emerald-400/70">Loading project tree…</div>
          ) : (
            files.map((f) => {
              const active = f.path === selectedPath;
              return (
                <button
                  key={f.path}
                  type="button"
                  onClick={() => setSelectedPath(f.path)}
                  className={`w-full text-left px-2.5 py-2 rounded-lg text-xs font-mono-tabular flex items-center gap-2 transition-colors cursor-pointer ${
                    active
                      ? 'bg-emerald-500/20 text-emerald-200 border border-emerald-500/30'
                      : 'text-emerald-300/75 hover:bg-[#0B1510]'
                  }`}
                >
                  <FileCode2 className="w-3.5 h-3.5 shrink-0 text-emerald-400/80" />
                  <span className="truncate">{f.path}</span>
                </button>
              );
            })
          )}
        </div>

        {/* Source Viewer */}
        <div className="flex-1 min-h-0 overflow-auto p-4 bg-[#030604]">
          {selectedPath && (
            <div className="text-[11px] font-mono-tabular text-emerald-400/90 mb-2">{selectedPath}</div>
          )}
          <pre className="text-xs font-mono-tabular text-emerald-100/90 leading-relaxed whitespace-pre">
            {loadingFile ? 'Loading file…' : fileContent}
          </pre>
        </div>
      </div>
    </div>
  );
}
