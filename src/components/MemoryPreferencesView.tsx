import { useState } from 'react';
import { ArrowLeft, Brain, Check, Edit3, Plus, RotateCcw, Search, Trash2 } from 'lucide-react';
import type { AdaptivePreferences, MemoryItem, SupportedLanguage } from '../types';

interface MemoryPreferencesViewProps {
  memories: MemoryItem[];
  preferences: AdaptivePreferences;
  onAddMemory: (item: { category: string; title: string; content: string }) => void;
  onUpdateMemory: (id: string, patch: Partial<Pick<MemoryItem, 'title' | 'content' | 'category'>>) => void;
  onDeleteMemory: (id: string) => void;
  onUpdatePreferences: (patch: Partial<AdaptivePreferences>) => void;
  onResetPreferences: () => void;
  onBackHome: () => void;
}

const SENSITIVE_PATTERN = /(password|passcode|otp|one[- ]time|pin\b|cvv|bank account|secret key)/i;

export function MemoryPreferencesView({
  memories,
  preferences,
  onAddMemory,
  onUpdateMemory,
  onDeleteMemory,
  onUpdatePreferences,
  onResetPreferences,
  onBackHome,
}: MemoryPreferencesViewProps) {
  const [tab, setTab] = useState<'memory' | 'preferences'>('memory');
  const [query, setQuery] = useState('');
  const [newTitle, setNewTitle] = useState('');
  const [newContent, setNewContent] = useState('');
  const [newCategory, setNewCategory] = useState('preference');
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editText, setEditText] = useState('');
  const [guardError, setGuardError] = useState<string | null>(null);

  const filtered = memories.filter((m) => {
    const q = query.trim().toLowerCase();
    if (!q) return true;
    return (
      m.title.toLowerCase().includes(q) ||
      m.content.toLowerCase().includes(q) ||
      m.category.toLowerCase().includes(q)
    );
  });

  const handleAdd = (e: React.FormEvent) => {
    e.preventDefault();
    setGuardError(null);
    if (!newTitle.trim() || !newContent.trim()) return;
    if (SENSITIVE_PATTERN.test(newTitle) || SENSITIVE_PATTERN.test(newContent)) {
      setGuardError('Blocked: passwords, OTPs, and PINs cannot be saved in conversational memory.');
      return;
    }
    onAddMemory({ category: newCategory, title: newTitle.trim(), content: newContent.trim() });
    setNewTitle('');
    setNewContent('');
  };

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

        <div className="font-display text-sm font-semibold text-emerald-50">Memory & Learning</div>

        <div className="w-12" />
      </div>

      {/* Tab Bar */}
      <div className="px-4 pt-3 shrink-0">
        <div className="grid grid-cols-2 gap-1 p-1 rounded-xl bg-[#0B1510] border border-emerald-500/15">
          <button
            type="button"
            onClick={() => setTab('memory')}
            className={`min-h-[40px] rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
              tab === 'memory' ? 'bg-emerald-500 text-[#031009]' : 'text-emerald-200'
            }`}
          >
            Memories ({memories.length})
          </button>
          <button
            type="button"
            onClick={() => setTab('preferences')}
            className={`min-h-[40px] rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
              tab === 'preferences' ? 'bg-emerald-500 text-[#031009]' : 'text-emerald-200'
            }`}
          >
            Adaptive Style
          </button>
        </div>
      </div>

      <div className="flex-1 overflow-y-auto p-4 space-y-4">
        {tab === 'memory' ? (
          <>
            <div className="relative">
              <Search className="w-4 h-4 text-emerald-400/70 absolute left-3.5 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search stored memories..."
                className="w-full min-h-[44px] bg-[#0B1510] border border-emerald-500/20 rounded-xl pl-10 pr-3 text-sm text-emerald-50 placeholder:text-emerald-500/50 focus:outline-none focus:border-emerald-400"
              />
            </div>

            <form onSubmit={handleAdd} className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2.5">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-emerald-300">Add Approved Memory</span>
                <select
                  value={newCategory}
                  onChange={(e) => setNewCategory(e.target.value)}
                  className="bg-[#060E0A] border border-emerald-500/25 rounded-lg px-2 py-1 text-xs text-emerald-100"
                >
                  <option value="preference">Preference</option>
                  <option value="project">Project</option>
                  <option value="task">Task</option>
                  <option value="personal_context">Personal</option>
                </select>
              </div>
              <input
                type="text"
                value={newTitle}
                onChange={(e) => setNewTitle(e.target.value)}
                placeholder="Memory title (e.g., Current App Project)"
                className="w-full min-h-[40px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50 placeholder:text-emerald-500/50"
              />
              <textarea
                rows={2}
                value={newContent}
                onChange={(e) => setNewContent(e.target.value)}
                placeholder="Detail to remember..."
                className="w-full bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 py-2 text-xs text-emerald-50 placeholder:text-emerald-500/50"
              />
              {guardError && <p className="text-xs text-rose-300">{guardError}</p>}
              <button
                type="submit"
                className="w-full min-h-[42px] rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
              >
                <Plus className="w-4 h-4" />
                <span>Save Memory</span>
              </button>
            </form>

            <div className="space-y-2.5">
              {filtered.length === 0 ? (
                <div className="text-center py-8 text-xs text-emerald-400/70">
                  <Brain className="w-7 h-7 mx-auto mb-2 opacity-60" />
                  No matching approved memories stored.
                </div>
              ) : (
                filtered.map((mem) => (
                  <div
                    key={mem.id}
                    className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-1.5"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <div className="text-xs font-semibold text-emerald-100">{mem.title}</div>
                        <div className="text-[11px] text-emerald-400/75">
                          {mem.category} · Updated {new Date(mem.updatedAt).toLocaleDateString()}
                        </div>
                      </div>
                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          aria-label="Edit Memory"
                          onClick={() => {
                            setEditingId(mem.id);
                            setEditText(mem.content);
                          }}
                          className="min-h-[36px] min-w-[36px] rounded-lg hover:bg-emerald-500/15 text-emerald-300 flex items-center justify-center cursor-pointer"
                        >
                          <Edit3 className="w-3.5 h-3.5" />
                        </button>
                        <button
                          type="button"
                          aria-label="Delete Memory"
                          onClick={() => onDeleteMemory(mem.id)}
                          className="min-h-[36px] min-w-[36px] rounded-lg hover:bg-rose-500/15 text-rose-300 flex items-center justify-center cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>

                    {editingId === mem.id ? (
                      <div className="flex gap-2 pt-1">
                        <input
                          type="text"
                          value={editText}
                          onChange={(e) => setEditText(e.target.value)}
                          className="flex-1 min-h-[38px] bg-[#060E0A] border border-emerald-500/30 rounded-lg px-2.5 text-xs text-emerald-50"
                        />
                        <button
                          type="button"
                          onClick={() => {
                            if (editText.trim() && !SENSITIVE_PATTERN.test(editText)) {
                              onUpdateMemory(mem.id, { content: editText.trim() });
                            }
                            setEditingId(null);
                          }}
                          className="min-h-[38px] px-3 rounded-lg bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center gap-1 cursor-pointer"
                        >
                          <Check className="w-3.5 h-3.5" />
                          <span>Save</span>
                        </button>
                      </div>
                    ) : (
                      <p className="text-xs text-emerald-200/85 leading-relaxed">{mem.content}</p>
                    )}
                  </div>
                ))
              )}
            </div>
          </>
        ) : (
          <div className="space-y-4">
            <div className="p-4 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-4">
              <div>
                <label className="block text-xs font-medium text-emerald-300 mb-1.5">Preferred Language</label>
                <select
                  value={preferences.preferredLanguage}
                  onChange={(e) => onUpdatePreferences({ preferredLanguage: e.target.value as SupportedLanguage })}
                  className="w-full min-h-[44px] bg-[#060E0A] border border-emerald-500/25 rounded-xl px-3 text-sm text-emerald-50"
                >
                  {(['Auto', 'English', 'Hinglish', 'Hindi', 'Urdu', 'Arabic'] as SupportedLanguage[]).map((l) => (
                    <option key={l} value={l}>
                      {l}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label className="block text-xs font-medium text-emerald-300 mb-1.5">Response Depth</label>
                <div className="grid grid-cols-3 gap-2">
                  {(['concise', 'balanced', 'detailed'] as const).map((len) => (
                    <button
                      key={len}
                      type="button"
                      onClick={() => onUpdatePreferences({ responseLength: len })}
                      className={`min-h-[40px] rounded-xl text-xs font-medium capitalize cursor-pointer ${
                        preferences.responseLength === len
                          ? 'bg-emerald-500 text-[#031009] font-semibold'
                          : 'bg-[#060E0A] border border-emerald-500/20 text-emerald-200'
                      }`}
                    >
                      {len}
                    </button>
                  ))}
                </div>
              </div>

              <div>
                <label className="block text-xs font-medium text-emerald-300 mb-1.5">Communication Tone</label>
                <div className="grid grid-cols-3 gap-2">
                  {(['natural', 'casual', 'formal'] as const).map((tone) => (
                    <button
                      key={tone}
                      type="button"
                      onClick={() => onUpdatePreferences({ communicationTone: tone })}
                      className={`min-h-[40px] rounded-xl text-xs font-medium capitalize cursor-pointer ${
                        preferences.communicationTone === tone
                          ? 'bg-emerald-500 text-[#031009] font-semibold'
                          : 'bg-[#060E0A] border border-emerald-500/20 text-emerald-200'
                      }`}
                    >
                      {tone}
                    </button>
                  ))}
                </div>
              </div>

              <button
                type="button"
                onClick={onResetPreferences}
                className="w-full min-h-[44px] rounded-xl bg-[#060E0A] border border-emerald-500/20 text-emerald-200 text-xs font-medium flex items-center justify-center gap-2 cursor-pointer"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                <span>Reset Adaptive Preferences</span>
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
