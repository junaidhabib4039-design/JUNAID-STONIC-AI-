import { useCallback, useEffect, useState } from 'react';
import type { User } from 'firebase/auth';
import {
  ArrowLeft,
  Calendar,
  CheckCircle2,
  Circle,
  ClipboardList,
  ExternalLink,
  FileSpreadsheet,
  FileText,
  FolderOpen,
  LogOut,
  Mail,
  Plus,
  RefreshCw,
  Send,
  Trash2,
  Users,
} from 'lucide-react';
import { GoogleSignInButton } from './GoogleSignInButton';
import {
  createCalendarEvent,
  createGoogleDoc,
  createGoogleSheet,
  createGoogleTask,
  deleteCalendarEvent,
  deleteDriveFile,
  deleteGoogleTask,
  listCalendarEvents,
  listDriveFiles,
  listGmailMessages,
  listGoogleContacts,
  listGoogleTasks,
  readGoogleDocText,
  readGoogleFormDetails,
  readGoogleSheetPreview,
  readGoogleSlidesSummary,
  sendGmailMessage,
  toggleGoogleTaskStatus,
  WorkspaceAuthError,
  type CalendarEventSummary,
  type ContactSummary,
  type DriveFileSummary,
  type GmailMessageSummary,
  type GoogleTaskListSummary,
  type GoogleTaskSummary,
} from '../services/googleWorkspace';

type WorkspaceTab = 'gmail' | 'calendar' | 'drive' | 'docs' | 'tasks' | 'forms' | 'contacts';

interface PendingConfirmation {
  title: string;
  description: string;
  confirmLabel: string;
  destructive?: boolean;
  run: () => Promise<void>;
}

interface GoogleAppsViewProps {
  user: User | null;
  token: string | null;
  isCheckingAuth: boolean;
  needsAuth: boolean;
  isLoggingIn: boolean;
  authNotice: string | null;
  onLogin: () => Promise<void>;
  onLogout: () => Promise<void>;
  onAuth401: () => void;
  onBackHome: () => void;
}

export function GoogleAppsView({
  user,
  token,
  isCheckingAuth,
  needsAuth,
  isLoggingIn,
  authNotice,
  onLogin,
  onLogout,
  onAuth401,
  onBackHome,
}: GoogleAppsViewProps) {
  const [activeTab, setActiveTab] = useState<WorkspaceTab>('gmail');
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [statusBanner, setStatusBanner] = useState<string | null>(null);
  const [confirmModal, setConfirmModal] = useState<PendingConfirmation | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);

  // Live Google Workspace states (strictly populated only from real API calls)
  const [emails, setEmails] = useState<GmailMessageSummary[]>([]);
  const [events, setEvents] = useState<CalendarEventSummary[]>([]);
  const [driveFiles, setDriveFiles] = useState<DriveFileSummary[]>([]);
  const [officeFiles, setOfficeFiles] = useState<DriveFileSummary[]>([]);
  const [formFiles, setFormFiles] = useState<DriveFileSummary[]>([]);
  const [taskLists, setTaskLists] = useState<GoogleTaskListSummary[]>([]);
  const [tasks, setTasks] = useState<GoogleTaskSummary[]>([]);
  const [contacts, setContacts] = useState<ContactSummary[]>([]);

  // Detail preview box for Docs / Sheets / Slides / Forms
  const [previewTitle, setPreviewTitle] = useState<string | null>(null);
  const [previewBody, setPreviewBody] = useState<string | null>(null);

  // Forms for user-initiated actions (gated behind confirmation modal)
  const [emailTo, setEmailTo] = useState('');
  const [emailSubj, setEmailSubj] = useState('');
  const [emailBody, setEmailBody] = useState('');

  const [eventTitle, setEventTitle] = useState('');
  const [eventStart, setEventStart] = useState('');

  const [newTaskTitle, setNewTaskTitle] = useState('');
  const [newDocTitle, setNewDocTitle] = useState('');
  const [newSheetTitle, setNewSheetTitle] = useState('');

  const loadTab = useCallback(
    async (tab: WorkspaceTab) => {
      if (!token) return;
      setLoading(true);
      setErrorMsg(null);
      try {
        if (tab === 'gmail') {
          setEmails(await listGmailMessages(token));
        } else if (tab === 'calendar') {
          setEvents(await listCalendarEvents(token));
        } else if (tab === 'drive') {
          setDriveFiles(await listDriveFiles(token, { pageSize: 25 }));
        } else if (tab === 'docs') {
          const all = await listDriveFiles(token, { pageSize: 30 });
          setOfficeFiles(
            all.filter((f) =>
              [
                'application/vnd.google-apps.document',
                'application/vnd.google-apps.spreadsheet',
                'application/vnd.google-apps.presentation',
              ].includes(f.mimeType)
            )
          );
        } else if (tab === 'tasks') {
          const res = await listGoogleTasks(token);
          setTaskLists(res.lists);
          setTasks(res.tasks);
        } else if (tab === 'forms') {
          setFormFiles(
            await listDriveFiles(token, {
              mimeTypeFilter: 'application/vnd.google-apps.form',
              pageSize: 20,
            })
          );
        } else if (tab === 'contacts') {
          setContacts(await listGoogleContacts(token));
        }
      } catch (err) {
        if (err instanceof WorkspaceAuthError) {
          onAuth401();
        } else {
          setErrorMsg(err instanceof Error ? err.message : 'Failed to load Google Workspace data.');
        }
      } finally {
        setLoading(false);
      }
    },
    [onAuth401, token]
  );

  useEffect(() => {
    if (token && !needsAuth) {
      void loadTab(activeTab);
    }
  }, [activeTab, loadTab, needsAuth, token]);

  const executeConfirmation = async () => {
    if (!confirmModal) return;
    setConfirmBusy(true);
    setErrorMsg(null);
    try {
      await confirmModal.run();
      setConfirmModal(null);
    } catch (err) {
      if (err instanceof WorkspaceAuthError) {
        setConfirmModal(null);
        onAuth401();
      } else {
        setErrorMsg(err instanceof Error ? err.message : 'Action failed.');
      }
    } finally {
      setConfirmBusy(false);
    }
  };

  const tabs: Array<{ id: WorkspaceTab; label: string; icon: typeof Mail }> = [
    { id: 'gmail', label: 'Gmail', icon: Mail },
    { id: 'calendar', label: 'Calendar', icon: Calendar },
    { id: 'drive', label: 'Drive', icon: FolderOpen },
    { id: 'docs', label: 'Docs·Sheets', icon: FileText },
    { id: 'tasks', label: 'Tasks', icon: CheckCircle2 },
    { id: 'forms', label: 'Forms', icon: ClipboardList },
    { id: 'contacts', label: 'Contacts', icon: Users },
  ];

  const renderSkeleton = () => (
    <div className="space-y-2.5 animate-pulse">
      {[1, 2, 3, 4].map((n) => (
        <div key={n} className="h-16 rounded-2xl bg-[#0B1510] border border-emerald-500/15" />
      ))}
    </div>
  );

  return (
    <div className="flex flex-col h-full">
      {/* Header */}
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A]/90 shrink-0">
        <button
          type="button"
          onClick={onBackHome}
          className="min-h-[42px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="font-display text-sm font-semibold text-emerald-50">Google Apps Hub</div>

        {token ? (
          <button
            type="button"
            onClick={() => void loadTab(activeTab)}
            aria-label="Refresh Google App"
            className="min-h-[40px] min-w-[40px] rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-300 flex items-center justify-center cursor-pointer"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        ) : (
          <div className="w-10" />
        )}
      </div>

      {/* Signed-Out / Auth Checking Gate (NEVER shows fake data) */}
      {isCheckingAuth ? (
        <div className="flex-1 flex flex-col items-center justify-center p-6 gap-3">
          <div className="w-9 h-9 rounded-full border-2 border-emerald-500 border-t-transparent animate-spin" />
          <p className="text-xs text-emerald-300/80">Checking Google connection…</p>
        </div>
      ) : needsAuth || !token ? (
        <div className="flex-1 flex flex-col items-center justify-center p-6 text-center space-y-5">
          <div className="w-full max-w-sm p-5 rounded-2xl bg-[#0B1510] border border-emerald-500/25 space-y-4 shadow-xl">
            <div className="font-display text-base font-bold text-emerald-50">
              Connect All Google Apps
            </div>
            <p className="text-xs text-emerald-200/80 leading-relaxed">
              Sign in with Google so JUNAID AI can access your real Gmail, Google Calendar, Drive,
              Docs, Sheets, Slides, Tasks, Forms, and Contacts — always asking your confirmation
              before sending emails, creating events, or deleting files.
            </p>
            <div className="flex justify-center pt-1">
              <GoogleSignInButton
                onClick={() => void onLogin()}
                disabled={isLoggingIn}
                label={isLoggingIn ? 'Connecting…' : 'Sign in with Google'}
              />
            </div>
            {authNotice && (
              <p className="text-xs text-amber-300 bg-amber-950/40 border border-amber-500/30 rounded-xl px-3 py-2">
                {authNotice}
              </p>
            )}
          </div>
        </div>
      ) : (
        <>
          {/* Signed-in Identity Bar */}
          <div className="flex items-center justify-between px-4 py-2 bg-[#07110C] border-b border-emerald-500/15 text-xs shrink-0">
            <div className="min-w-0">
              <span className="text-emerald-400 font-semibold">Connected:</span>{' '}
              <span className="text-emerald-100 truncate">{user?.email || user?.displayName}</span>
            </div>
            <button
              type="button"
              onClick={() => void onLogout()}
              className="flex items-center gap-1 text-[11px] text-rose-300 hover:underline shrink-0 ml-2 cursor-pointer"
            >
              <LogOut className="w-3.5 h-3.5" />
              <span>Disconnect</span>
            </button>
          </div>

          {/* Service Tabs */}
          <div className="flex items-center gap-1.5 px-3 py-2 overflow-x-auto border-b border-emerald-500/15 bg-[#050C09] shrink-0">
            {tabs.map((t) => {
              const Icon = t.icon;
              const active = activeTab === t.id;
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => {
                    setPreviewTitle(null);
                    setPreviewBody(null);
                    setActiveTab(t.id);
                  }}
                  className={`min-h-[36px] px-3 rounded-xl text-xs font-medium flex items-center gap-1.5 whitespace-nowrap cursor-pointer transition-colors ${
                    active
                      ? 'bg-emerald-500 text-[#031009] font-semibold'
                      : 'bg-[#0B1510] border border-emerald-500/20 text-emerald-200'
                  }`}
                >
                  <Icon className="w-3.5 h-3.5" />
                  <span>{t.label}</span>
                </button>
              );
            })}
          </div>

          {/* Active Workspace Content */}
          <div className="flex-1 overflow-y-auto p-4 space-y-3">
            {statusBanner && (
              <div className="p-2.5 rounded-xl bg-emerald-950/60 border border-emerald-400/40 text-xs text-emerald-200 flex items-center justify-between">
                <span>{statusBanner}</span>
                <button
                  type="button"
                  onClick={() => setStatusBanner(null)}
                  className="text-emerald-400 text-[11px] ml-2 cursor-pointer"
                >
                  Dismiss
                </button>
              </div>
            )}

            {errorMsg && (
              <div className="p-3 rounded-xl bg-rose-950/60 border border-rose-500/35 text-xs text-rose-200">
                {errorMsg}
              </div>
            )}

            {previewTitle && (
              <div className="p-3.5 rounded-2xl bg-[#07130D] border border-emerald-400/35 space-y-2">
                <div className="flex items-center justify-between">
                  <div className="text-xs font-semibold text-emerald-200">{previewTitle}</div>
                  <button
                    type="button"
                    onClick={() => {
                      setPreviewTitle(null);
                      setPreviewBody(null);
                    }}
                    className="text-[11px] text-emerald-400 cursor-pointer"
                  >
                    Close
                  </button>
                </div>
                <pre className="text-xs text-emerald-100/90 whitespace-pre-wrap max-h-48 overflow-y-auto font-sans leading-relaxed">
                  {previewBody}
                </pre>
              </div>
            )}

            {loading ? (
              renderSkeleton()
            ) : (
              <>
                {/* GMAIL TAB */}
                {activeTab === 'gmail' && (
                  <div className="space-y-3">
                    <div className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2">
                      <div className="text-xs font-semibold text-emerald-300">Compose Email (Confirmed Before Send)</div>
                      <input
                        type="email"
                        value={emailTo}
                        onChange={(e) => setEmailTo(e.target.value)}
                        placeholder="Recipient email"
                        className="w-full min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                      />
                      <input
                        type="text"
                        value={emailSubj}
                        onChange={(e) => setEmailSubj(e.target.value)}
                        placeholder="Subject"
                        className="w-full min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                      />
                      <textarea
                        rows={2}
                        value={emailBody}
                        onChange={(e) => setEmailBody(e.target.value)}
                        placeholder="Message body"
                        className="w-full bg-[#060E0A] border border-emerald-500/20 rounded-xl p-2.5 text-xs text-emerald-50"
                      />
                      <button
                        type="button"
                        disabled={!emailTo.trim() || !emailSubj.trim()}
                        onClick={() => {
                          const to = emailTo.trim();
                          const subj = emailSubj.trim();
                          const body = emailBody.trim();
                          setConfirmModal({
                            title: 'Send Email via Gmail?',
                            description: `Send email to ${to} with subject "${subj}"?`,
                            confirmLabel: 'Send Email',
                            run: async () => {
                              await sendGmailMessage(token, to, subj, body);
                              setEmailTo('');
                              setEmailSubj('');
                              setEmailBody('');
                              setStatusBanner(`Email sent to ${to}`);
                              await loadTab('gmail');
                            },
                          });
                        }}
                        className="w-full min-h-[40px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 disabled:text-emerald-700 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                      >
                        <Send className="w-3.5 h-3.5" />
                        <span>Review & Send Email</span>
                      </button>
                    </div>

                    {emails.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No recent Gmail messages found.
                      </div>
                    ) : (
                      emails.map((m) => (
                        <div
                          key={m.id}
                          className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-1"
                        >
                          <div className="text-xs font-semibold text-emerald-50">{m.subject}</div>
                          <div className="text-[11px] text-emerald-400/80 truncate">{m.from}</div>
                          <p className="text-xs text-emerald-200/80 line-clamp-2">{m.snippet}</p>
                        </div>
                      ))
                    )}
                  </div>
                )}

                {/* CALENDAR TAB */}
                {activeTab === 'calendar' && (
                  <div className="space-y-3">
                    <div className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2">
                      <div className="text-xs font-semibold text-emerald-300">Schedule Calendar Event</div>
                      <input
                        type="text"
                        value={eventTitle}
                        onChange={(e) => setEventTitle(e.target.value)}
                        placeholder="Event title (e.g., Project sync)"
                        className="w-full min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                      />
                      <input
                        type="datetime-local"
                        value={eventStart}
                        onChange={(e) => setEventStart(e.target.value)}
                        className="w-full min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                      />
                      <button
                        type="button"
                        disabled={!eventTitle.trim() || !eventStart}
                        onClick={() => {
                          const title = eventTitle.trim();
                          const startIso = new Date(eventStart).toISOString();
                          setConfirmModal({
                            title: 'Create Calendar Event?',
                            description: `Add "${title}" on ${new Date(startIso).toLocaleString()}?`,
                            confirmLabel: 'Create Event',
                            run: async () => {
                              await createCalendarEvent(token, { summary: title, startIso });
                              setEventTitle('');
                              setEventStart('');
                              setStatusBanner(`Created event: ${title}`);
                              await loadTab('calendar');
                            },
                          });
                        }}
                        className="w-full min-h-[40px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 disabled:text-emerald-700 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                      >
                        <Plus className="w-3.5 h-3.5" />
                        <span>Add to Google Calendar</span>
                      </button>
                    </div>

                    {events.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No upcoming calendar events found.
                      </div>
                    ) : (
                      events.map((ev) => (
                        <div
                          key={ev.id}
                          className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 flex items-center justify-between gap-2"
                        >
                          <div className="min-w-0">
                            <div className="text-xs font-semibold text-emerald-50 truncate">{ev.summary}</div>
                            <div className="text-[11px] text-emerald-400/80 font-mono-tabular">
                              {new Date(ev.start).toLocaleString()}
                            </div>
                          </div>
                          <button
                            type="button"
                            onClick={() =>
                              setConfirmModal({
                                title: 'Delete Calendar Event?',
                                description: `Delete "${ev.summary}" from Google Calendar?`,
                                confirmLabel: 'Delete Event',
                                destructive: true,
                                run: async () => {
                                  await deleteCalendarEvent(token, ev.id);
                                  setStatusBanner(`Deleted event: ${ev.summary}`);
                                  await loadTab('calendar');
                                },
                              })
                            }
                            aria-label="Delete Event"
                            className="min-h-[36px] min-w-[36px] rounded-xl text-rose-300/80 hover:text-rose-300 flex items-center justify-center cursor-pointer"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </div>
                      ))
                    )}
                  </div>
                )}

                {/* DRIVE TAB */}
                {activeTab === 'drive' && (
                  <div className="space-y-2.5">
                    {driveFiles.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No Drive files found.
                      </div>
                    ) : (
                      driveFiles.map((f) => (
                        <div
                          key={f.id}
                          className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 flex items-center justify-between gap-2"
                        >
                          <div className="min-w-0">
                            <div className="text-xs font-semibold text-emerald-50 truncate">{f.name}</div>
                            <div className="text-[11px] text-emerald-400/75 truncate">
                              {f.mimeType.replace('application/vnd.google-apps.', 'Google ')}
                            </div>
                          </div>
                          <div className="flex items-center gap-1 shrink-0">
                            {f.webViewLink && (
                              <a
                                href={f.webViewLink}
                                target="_blank"
                                rel="noopener noreferrer"
                                aria-label="Open in Drive"
                                className="min-h-[36px] min-w-[36px] rounded-xl text-emerald-300 flex items-center justify-center"
                              >
                                <ExternalLink className="w-4 h-4" />
                              </a>
                            )}
                            <button
                              type="button"
                              onClick={() =>
                                setConfirmModal({
                                  title: 'Delete Google Drive File?',
                                  description: `Permanently delete "${f.name}" from your Google Drive?`,
                                  confirmLabel: 'Delete File',
                                  destructive: true,
                                  run: async () => {
                                    await deleteDriveFile(token, f.id);
                                    setStatusBanner(`Deleted: ${f.name}`);
                                    await loadTab('drive');
                                  },
                                })
                              }
                              aria-label="Delete Drive File"
                              className="min-h-[36px] min-w-[36px] rounded-xl text-rose-300/80 flex items-center justify-center cursor-pointer"
                            >
                              <Trash2 className="w-4 h-4" />
                            </button>
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                )}

                {/* DOCS / SHEETS / SLIDES TAB */}
                {activeTab === 'docs' && (
                  <div className="space-y-3">
                    <div className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2">
                      <div className="text-xs font-semibold text-emerald-300">Create Doc or Sheet</div>
                      <div className="flex gap-2">
                        <input
                          type="text"
                          value={newDocTitle}
                          onChange={(e) => setNewDocTitle(e.target.value)}
                          placeholder="New Google Doc title..."
                          className="flex-1 min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                        />
                        <button
                          type="button"
                          disabled={!newDocTitle.trim()}
                          onClick={() => {
                            const title = newDocTitle.trim();
                            setConfirmModal({
                              title: 'Create Google Doc?',
                              description: `Create a new Google Doc named "${title}"?`,
                              confirmLabel: 'Create Doc',
                              run: async () => {
                                await createGoogleDoc(token, title);
                                setNewDocTitle('');
                                setStatusBanner(`Created Doc: ${title}`);
                                await loadTab('docs');
                              },
                            });
                          }}
                          className="px-3 min-h-[38px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 text-[#031009] text-xs font-semibold cursor-pointer"
                        >
                          + Doc
                        </button>
                      </div>
                      <div className="flex gap-2">
                        <input
                          type="text"
                          value={newSheetTitle}
                          onChange={(e) => setNewSheetTitle(e.target.value)}
                          placeholder="New Google Sheet title..."
                          className="flex-1 min-h-[38px] bg-[#060E0A] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50"
                        />
                        <button
                          type="button"
                          disabled={!newSheetTitle.trim()}
                          onClick={() => {
                            const title = newSheetTitle.trim();
                            setConfirmModal({
                              title: 'Create Google Sheet?',
                              description: `Create a new Google Sheet named "${title}"?`,
                              confirmLabel: 'Create Sheet',
                              run: async () => {
                                await createGoogleSheet(token, title);
                                setNewSheetTitle('');
                                setStatusBanner(`Created Sheet: ${title}`);
                                await loadTab('docs');
                              },
                            });
                          }}
                          className="px-3 min-h-[38px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 text-[#031009] text-xs font-semibold cursor-pointer"
                        >
                          + Sheet
                        </button>
                      </div>
                    </div>

                    {officeFiles.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No Google Docs, Sheets, or Slides found.
                      </div>
                    ) : (
                      officeFiles.map((f) => (
                        <button
                          key={f.id}
                          type="button"
                          onClick={async () => {
                            setPreviewTitle(f.name);
                            setPreviewBody('Loading content…');
                            try {
                              if (f.mimeType.includes('document')) {
                                const d = await readGoogleDocText(token, f.id);
                                setPreviewBody(d.text);
                              } else if (f.mimeType.includes('spreadsheet')) {
                                const s = await readGoogleSheetPreview(token, f.id);
                                setPreviewBody(
                                  `Tab: ${s.sheetName}\n\n` +
                                    s.rows.map((r) => r.join(' | ')).join('\n')
                                );
                              } else {
                                const p = await readGoogleSlidesSummary(token, f.id);
                                setPreviewBody(
                                  `${p.slideCount} slides\n\n` + p.slideSnippets.join('\n')
                                );
                              }
                            } catch (err) {
                              if (err instanceof WorkspaceAuthError) onAuth401();
                              else setPreviewBody('Could not read file content.');
                            }
                          }}
                          className="w-full text-left p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 hover:border-emerald-400/45 flex items-center gap-3 cursor-pointer"
                        >
                          <FileSpreadsheet className="w-4 h-4 text-emerald-400 shrink-0" />
                          <div className="min-w-0">
                            <div className="text-xs font-semibold text-emerald-50 truncate">{f.name}</div>
                            <div className="text-[11px] text-emerald-400/75">
                              {f.mimeType.split('.').pop()?.toUpperCase()} · Tap to preview
                            </div>
                          </div>
                        </button>
                      ))
                    )}
                  </div>
                )}

                {/* TASKS TAB */}
                {activeTab === 'tasks' && (
                  <div className="space-y-3">
                    <div className="flex gap-2">
                      <input
                        type="text"
                        value={newTaskTitle}
                        onChange={(e) => setNewTaskTitle(e.target.value)}
                        placeholder="Add a Google Task..."
                        className="flex-1 min-h-[40px] bg-[#0B1510] border border-emerald-500/25 rounded-xl px-3 text-xs text-emerald-50"
                      />
                      <button
                        type="button"
                        disabled={!newTaskTitle.trim()}
                        onClick={() => {
                          const title = newTaskTitle.trim();
                          const listId = taskLists[0]?.id || '@default';
                          setConfirmModal({
                            title: 'Add Google Task?',
                            description: `Add "${title}" to your Google Tasks list?`,
                            confirmLabel: 'Add Task',
                            run: async () => {
                              await createGoogleTask(token, listId, title);
                              setNewTaskTitle('');
                              setStatusBanner(`Added task: ${title}`);
                              await loadTab('tasks');
                            },
                          });
                        }}
                        className="px-3.5 min-h-[40px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 text-[#031009] text-xs font-semibold cursor-pointer"
                      >
                        Add
                      </button>
                    </div>

                    {tasks.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No Google Tasks found.
                      </div>
                    ) : (
                      tasks.map((t) => (
                        <div
                          key={t.id}
                          className="p-3 rounded-2xl bg-[#0B1510] border border-emerald-500/20 flex items-center justify-between gap-2"
                        >
                          <button
                            type="button"
                            onClick={() =>
                              setConfirmModal({
                                title: 'Update Google Task?',
                                description: `Mark "${t.title}" as ${
                                  t.status === 'completed' ? 'incomplete' : 'completed'
                                }?`,
                                confirmLabel: 'Update Task',
                                run: async () => {
                                  await toggleGoogleTaskStatus(token, t);
                                  await loadTab('tasks');
                                },
                              })
                            }
                            className="flex items-center gap-2.5 text-left min-w-0 cursor-pointer"
                          >
                            {t.status === 'completed' ? (
                              <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" />
                            ) : (
                              <Circle className="w-4 h-4 text-emerald-400/70 shrink-0" />
                            )}
                            <span
                              className={`text-xs truncate ${
                                t.status === 'completed'
                                  ? 'line-through text-emerald-400/60'
                                  : 'text-emerald-50'
                              }`}
                            >
                              {t.title}
                            </span>
                          </button>
                          <button
                            type="button"
                            onClick={() =>
                              setConfirmModal({
                                title: 'Delete Google Task?',
                                description: `Delete "${t.title}" from Google Tasks?`,
                                confirmLabel: 'Delete Task',
                                destructive: true,
                                run: async () => {
                                  await deleteGoogleTask(token, t.listId, t.id);
                                  await loadTab('tasks');
                                },
                              })
                            }
                            aria-label="Delete Task"
                            className="min-h-[34px] min-w-[34px] text-rose-300/75 flex items-center justify-center cursor-pointer"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </div>
                      ))
                    )}
                  </div>
                )}

                {/* FORMS TAB */}
                {activeTab === 'forms' && (
                  <div className="space-y-2.5">
                    {formFiles.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No Google Forms found in your Drive.
                      </div>
                    ) : (
                      formFiles.map((f) => (
                        <button
                          key={f.id}
                          type="button"
                          onClick={async () => {
                            setPreviewTitle(f.name);
                            setPreviewBody('Loading Google Form questions…');
                            try {
                              const details = await readGoogleFormDetails(token, f.id);
                              setPreviewBody(
                                `${details.description ? details.description + '\n\n' : ''}Questions:\n` +
                                  (details.questions.length > 0
                                    ? details.questions.map((q, i) => `${i + 1}. ${q}`).join('\n')
                                    : '(No questions)')
                              );
                            } catch (err) {
                              if (err instanceof WorkspaceAuthError) onAuth401();
                              else setPreviewBody('Could not read form structure.');
                            }
                          }}
                          className="w-full text-left p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 hover:border-emerald-400/45 cursor-pointer"
                        >
                          <div className="text-xs font-semibold text-emerald-50">{f.name}</div>
                          <div className="text-[11px] text-emerald-400/75">Tap to inspect Form items</div>
                        </button>
                      ))
                    )}
                  </div>
                )}

                {/* CONTACTS TAB */}
                {activeTab === 'contacts' && (
                  <div className="space-y-2">
                    {contacts.length === 0 ? (
                      <div className="text-center py-8 text-xs text-emerald-400/75">
                        No Google Contacts found.
                      </div>
                    ) : (
                      contacts.map((c) => (
                        <div
                          key={c.resourceName}
                          className="p-3 rounded-2xl bg-[#0B1510] border border-emerald-500/20"
                        >
                          <div className="text-xs font-semibold text-emerald-50">{c.name}</div>
                          <div className="text-[11px] text-emerald-300/80">
                            {[c.email, c.phone].filter(Boolean).join(' · ') || 'No email/phone listed'}
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                )}
              </>
            )}
          </div>
        </>
      )}

      {/* MANDATORY Explicit Confirmation Dialog Before Any Mutating/Destructive Workspace Action */}
      {confirmModal && (
        <div className="fixed inset-0 z-[75] flex items-center justify-center bg-black/75 backdrop-blur-sm p-4">
          <div className="w-full max-w-sm rounded-2xl bg-[#07110C] border border-emerald-500/35 p-5 space-y-4 shadow-2xl">
            <div className="font-display text-base font-bold text-emerald-50">{confirmModal.title}</div>
            <p className="text-xs text-emerald-200/85 leading-relaxed">{confirmModal.description}</p>
            <div className="flex gap-2">
              <button
                type="button"
                disabled={confirmBusy}
                onClick={() => void executeConfirmation()}
                className={`flex-1 min-h-[42px] rounded-xl text-xs font-semibold cursor-pointer ${
                  confirmModal.destructive
                    ? 'bg-rose-600 text-white'
                    : 'bg-emerald-500 text-[#031009]'
                }`}
              >
                {confirmBusy ? 'Working…' : confirmModal.confirmLabel}
              </button>
              <button
                type="button"
                disabled={confirmBusy}
                onClick={() => setConfirmModal(null)}
                className="min-h-[42px] px-4 rounded-xl bg-[#0B1510] border border-emerald-500/25 text-xs text-emerald-200 cursor-pointer"
              >
                Cancel
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
