import { useCallback, useEffect, useRef, useState } from 'react';
import type { User } from 'firebase/auth';
import {
  Bell,
  Brain,
  Cloud,
  FolderCode,
  GitBranch,
  Globe,
  Menu,
  MessageSquare,
  Mic,
  Settings,
  X,
} from 'lucide-react';
import { StonicOrb } from './components/StonicOrb';
import { VoiceSessionView } from './components/VoiceSessionView';
import { ChatView } from './components/ChatView';
import { DiagramWorkshopView } from './components/DiagramWorkshopView';
import { MemoryPreferencesView } from './components/MemoryPreferencesView';
import { ProductivityRemindersView } from './components/ProductivityRemindersView';
import { SettingsView } from './components/TaskPlannerSettingsView';
import { AndroidProjectExplorer } from './components/AndroidProjectExplorer';
import { GoogleAppsView } from './components/GoogleAppsView';
import { LiveIntelView } from './components/LiveIntelView';
import { OfflineIndicator, PWAInstallButton } from './components/PWAInstallBanner';
import { usePersistentStore } from './hooks/usePersistentStore';
import {
  buildDraftFromTool,
  buildWorkspaceDraftFromTool,
  computeDueIso,
  extractPlanPayload,
  generateChatImage,
  streamAssistantReply,
} from './services/assistantClient';
import {
  googleLogout,
  googleSignIn,
  initGoogleAuth,
  invalidateGoogleAccessToken,
} from './services/googleAuth';
import {
  createCalendarEvent,
  createGoogleDoc,
  createGoogleSheet,
  createGoogleTask,
  deleteCalendarEvent,
  deleteDriveFile,
  sendGmailMessage,
  WorkspaceAuthError,
} from './services/googleWorkspace';
import {
  buildNativeAppIntentUrl,
  inferAppLaunchFromPlan,
  triggerAndroidAppLaunch,
  type LaunchedAppAction,
} from './services/phoneControl';
import type {
  AppScreen,
  ChatAttachment,
  ChatMessage,
  OrbState,
  WorkspaceActionDraft,
} from './types';

export default function App() {
  const {
    state,
    addMemory,
    updateMemory,
    deleteMemory,
    updatePreferences,
    resetPreferences,
    addReminder,
    toggleReminder,
    markReminderNotified,
    deleteReminder,
    addProductivity,
    toggleProductivity,
    deleteProductivity,
    addPlan,
    updatePlan,
    setMessages,
    clearAllData,
  } = usePersistentStore();

  const [screen, setScreen] = useState<AppScreen>('home');
  const [orbState, setOrbState] = useState<OrbState>('idle');
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [activeReminderToast, setActiveReminderToast] = useState<string | null>(null);
  const [proactiveMessage, setProactiveMessage] = useState<string | null>(null);
  const [proactiveLoading, setProactiveLoading] = useState(false);

  // Google Workspace Firebase Auth & Strict In-Memory Access Token
  const [isCheckingAuth, setIsCheckingAuth] = useState(true);
  const [needsAuth, setNeedsAuth] = useState(true);
  const [googleToken, setGoogleToken] = useState<string | null>(null);
  const [googleUser, setGoogleUser] = useState<User | null>(null);
  const [isLoggingIn, setIsLoggingIn] = useState(false);
  const [authNotice, setAuthNotice] = useState<string | null>(null);
  const [pendingVoiceWorkspaceAction, setPendingVoiceWorkspaceAction] =
    useState<WorkspaceActionDraft | null>(null);
  const [voiceWorkspaceBusy, setVoiceWorkspaceBusy] = useState(false);

  const chatAbortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    const unsubscribe = initGoogleAuth(
      (signedInUser, accessToken) => {
        setGoogleUser(signedInUser);
        setGoogleToken(accessToken);
        setNeedsAuth(false);
        setIsCheckingAuth(false);
      },
      () => {
        setGoogleUser(null);
        setGoogleToken(null);
        setNeedsAuth(true);
        setIsCheckingAuth(false);
      }
    );
    return unsubscribe;
  }, []);

  const handleGoogleLogin = useCallback(async () => {
    setIsLoggingIn(true);
    setAuthNotice(null);
    try {
      const result = await googleSignIn();
      if (result) {
        setGoogleToken(result.accessToken);
        setGoogleUser(result.user);
        setNeedsAuth(false);
      }
    } catch (err) {
      console.error('Google sign-in failed:', err);
      setAuthNotice('Sign-in was cancelled or blocked. Please allow pop-ups and try again.');
    } finally {
      setIsLoggingIn(false);
    }
  }, []);

  const handleGoogleLogout = useCallback(async () => {
    await googleLogout();
    setGoogleUser(null);
    setGoogleToken(null);
    setNeedsAuth(true);
  }, []);

  const handleAuth401 = useCallback(() => {
    invalidateGoogleAccessToken();
    setGoogleToken(null);
    setNeedsAuth(true);
    setAuthNotice('Your Google session expired. Please sign in again to continue.');
  }, []);

  const executeWorkspaceActionDraft = useCallback(
    async (draft: WorkspaceActionDraft): Promise<string> => {
      if (!googleToken) {
        throw new Error('Please connect your Google account in Google Apps Hub first.');
      }
      const p = draft.payload;
      if (draft.action === 'send_email') {
        const to = p.to || '';
        const subject = p.subject || '(No subject)';
        const body = p.body || '';
        await sendGmailMessage(googleToken, to, subject, body);
        return `Email sent to ${to}.`;
      }
      if (draft.action === 'create_calendar_event') {
        const title = p.title || 'New Event';
        const created = await createCalendarEvent(googleToken, {
          summary: title,
          startIso: p.startIso || new Date(Date.now() + 3600_000).toISOString(),
          endIso: p.endIso,
          description: p.body,
        });
        return `Scheduled Calendar event: ${created.summary}`;
      }
      if (draft.action === 'delete_calendar_event') {
        if (!p.itemId) throw new Error('Missing Calendar event ID.');
        await deleteCalendarEvent(googleToken, p.itemId);
        return 'Deleted Google Calendar event.';
      }
      if (draft.action === 'create_google_task') {
        const created = await createGoogleTask(
          googleToken,
          '@default',
          p.title || 'New Task',
          p.body
        );
        return `Added Google Task: ${created.title}`;
      }
      if (draft.action === 'create_google_doc') {
        const created = await createGoogleDoc(googleToken, p.title || 'JUNAID AI Document', p.body);
        return `Created Google Doc: ${created.title}`;
      }
      if (draft.action === 'create_google_sheet') {
        await createGoogleSheet(googleToken, p.title || 'JUNAID AI Sheet');
        return `Created Google Sheet: ${p.title || 'JUNAID AI Sheet'}`;
      }
      if (draft.action === 'delete_drive_file') {
        if (!p.itemId) throw new Error('Missing Drive file ID.');
        await deleteDriveFile(googleToken, p.itemId);
        return 'Deleted Google Drive file.';
      }
      throw new Error(`Unsupported Workspace action: ${draft.action}`);
    },
    [googleToken]
  );

  // Check due reminders every 10s
  useEffect(() => {
    const timer = setInterval(() => {
      const now = Date.now();
      for (const r of state.reminders) {
        if (!r.completed && !r.notified && new Date(r.dueAt).getTime() <= now) {
          markReminderNotified(r.id);
          setActiveReminderToast(`Ji Boss, waqt ho gaya: ${r.title}`);
          if (typeof Notification !== 'undefined' && Notification.permission === 'granted') {
            new Notification('JUNAID AI · Ji Boss', { body: r.title });
          }
        }
      }
    }, 10_000);
    return () => clearInterval(timer);
  }, [markReminderNotified, state.reminders]);

  // Background Human Reflection & Caring Follow-Up Questions (Module 07)
  const hiddenAtRef = useRef<number | null>(null);
  const lastProactiveToastAtRef = useRef<number>(0);

  const isCurrentlyQuietHours = useCallback(() => {
    if (!state.preferences.quietHoursEnabled) return false;
    const now = new Date();
    const cur = now.getHours() * 60 + now.getMinutes();
    const [sh, sm] = state.preferences.quietStart.split(':').map(Number);
    const [eh, em] = state.preferences.quietEnd.split(':').map(Number);
    const s = (sh || 23) * 60 + (sm || 0);
    const e = (eh || 7) * 60 + (em || 0);
    return s <= e ? cur >= s && cur <= e : cur >= s || cur <= e;
  }, [state.preferences.quietEnd, state.preferences.quietHoursEnabled, state.preferences.quietStart]);

  useEffect(() => {
    if (state.preferences.proactiveFrequency === 'off') return;
    const minCooldownMs =
      state.preferences.proactiveFrequency === 'low' ? 12 * 60_000 : 4 * 60_000;

    const triggerReflection = async (reason: 'resume' | 'periodic') => {
      if (isCurrentlyQuietHours()) return;
      if (Date.now() - lastProactiveToastAtRef.current < minCooldownMs) return;
      lastProactiveToastAtRef.current = Date.now();
      try {
        const res = await fetch('/api/proactive', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            reason,
            context: {
              memories: state.memories,
              preferences: state.preferences,
              reminders: state.reminders,
              tasks: state.productivity,
            },
          }),
        });
        if (!res.ok) return;
        const data = (await res.json()) as { suggestion?: string };
        const text = (data.suggestion ?? '').trim();
        if (!text) return;
        setProactiveMessage(text);
        setActiveReminderToast(text);
        if (typeof Notification !== 'undefined' && Notification.permission === 'granted') {
          new Notification('JUNAID AI', { body: text });
        }
      } catch {
        // ignore transient background reflection network errors
      }
    };

    const onVisibility = () => {
      if (document.hidden) {
        hiddenAtRef.current = Date.now();
      } else if (hiddenAtRef.current && Date.now() - hiddenAtRef.current > 45_000) {
        hiddenAtRef.current = null;
        void triggerReflection('resume');
      }
    };
    document.addEventListener('visibilitychange', onVisibility);
    const periodicId = setInterval(() => {
      if (!document.hidden) {
        void triggerReflection('periodic');
      }
    }, minCooldownMs);

    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      clearInterval(periodicId);
    };
  }, [
    isCurrentlyQuietHours,
    state.memories,
    state.preferences,
    state.productivity,
    state.reminders,
  ]);

  const handleRunPlan = useCallback(
    (planId: string) => {
      updatePlan(planId, (p) => ({
        ...p,
        status: 'running',
        steps: p.steps.map((s, idx) => (idx === 0 ? { ...s, status: 'running' } : s)),
      }));
      setTimeout(() => {
        updatePlan(planId, (p) => {
          if (p.status === 'cancelled' || p.status === 'paused') return p;
          return {
            ...p,
            status: 'completed',
            steps: p.steps.map((s) => ({ ...s, status: 'done' })),
          };
        });
      }, 1100);
    },
    [updatePlan]
  );

  const applyToolAction = useCallback(
    (
      action: { name: string; args: Record<string, unknown> },
      badgeCollector: string[],
      extraRef: {
        draft?: ReturnType<typeof buildDraftFromTool>;
        workspaceDraft?: WorkspaceActionDraft;
        appLaunch?: LaunchedAppAction;
        planId?: string;
      }
    ) => {
      const { name, args } = action;
      if (name === 'open_app') {
        const appName = String(args.appName ?? 'YouTube');
        const searchQuery = args.searchQuery ? String(args.searchQuery) : undefined;
        const launch = buildNativeAppIntentUrl(appName, searchQuery);
        extraRef.appLaunch = launch;
        const triggered = triggerAndroidAppLaunch(launch);
        badgeCollector.push(
          triggered
            ? `Launched ${launch.appName} App${searchQuery ? ` (${searchQuery})` : ''}`
            : `Ready: ${launch.appName} App${searchQuery ? ` (${searchQuery})` : ''}`
        );
      } else if (name === 'save_memory') {
        addMemory({
          category: String(args.category ?? 'preference'),
          title: String(args.title ?? 'Saved Note'),
          content: String(args.content ?? ''),
        });
        badgeCollector.push(`Memory saved: ${String(args.title ?? '')}`);
      } else if (name === 'update_preference') {
        const key = String(args.key ?? '');
        const value = String(args.value ?? '');
        if (
          key === 'preferred_language' &&
          ['Auto', 'English', 'Hinglish', 'Hindi', 'Urdu', 'Arabic'].includes(value)
        ) {
          updatePreferences({
            preferredLanguage: value as typeof state.preferences.preferredLanguage,
          });
        } else if (key === 'response_length' && ['concise', 'balanced', 'detailed'].includes(value)) {
          updatePreferences({ responseLength: value as 'concise' | 'balanced' | 'detailed' });
        } else if (key === 'communication_tone' && ['natural', 'casual', 'formal'].includes(value)) {
          updatePreferences({ communicationTone: value as 'natural' | 'casual' | 'formal' });
        }
        badgeCollector.push(`Preference adapted: ${key}`);
      } else if (name === 'create_reminder') {
        const dueAt = computeDueIso(args);
        const recurrenceRaw = String(args.recurrence ?? 'none');
        const recurrence =
          recurrenceRaw === 'daily' || recurrenceRaw === 'weekly' ? recurrenceRaw : 'none';
        addReminder({
          title: String(args.title ?? 'Reminder'),
          dueAt,
          recurrence,
        });
        badgeCollector.push(`Reminder scheduled`);
      } else if (name === 'add_productivity_item') {
        const rawKind = String(args.kind ?? 'todo');
        const kind =
          rawKind === 'note' || rawKind === 'project' || rawKind === 'event' ? rawKind : 'todo';
        addProductivity({
          kind,
          title: String(args.title ?? 'Task'),
          details: args.details ? String(args.details) : undefined,
        });
        badgeCollector.push(`Added ${kind}`);
      } else if (name === 'create_task_plan') {
        const payload = extractPlanPayload(args);
        const created = addPlan(payload.goal, payload.steps, payload.requiresConfirmation);
        extraRef.planId = created.id;
        badgeCollector.push(`Plan active (${payload.steps.length} steps)`);
        if (!extraRef.appLaunch) {
          const inferred = inferAppLaunchFromPlan(payload.goal, payload.steps);
          if (inferred) {
            extraRef.appLaunch = inferred;
            triggerAndroidAppLaunch(inferred);
          }
        }
        setTimeout(() => handleRunPlan(created.id), 150);
      } else if (name === 'prepare_communication') {
        extraRef.draft = buildDraftFromTool(args);
        const delayMins = Number(args.delayMinutes ?? 0);
        if (delayMins > 0) {
          addReminder({
            title: `Message ${String(args.recipient ?? 'friend')}: ${String(args.body ?? '')}`.trim(),
            dueAt: computeDueIso({ delayMinutes: delayMins }),
            recurrence: 'none',
          });
          badgeCollector.push(`Scheduled message reminder (${delayMins}m)`);
        } else {
          badgeCollector.push(`Draft ready for confirmation`);
        }
      } else if (name === 'fetch_workspace_data') {
        badgeCollector.push(`Read Google ${String(args.service ?? 'Apps')}`);
      } else if (name === 'prepare_workspace_action') {
        extraRef.workspaceDraft = buildWorkspaceDraftFromTool(args);
        badgeCollector.push(`Google Apps confirmation ready`);
      } else if (name === 'fetch_live_news') {
        badgeCollector.push(`Live News (${String(args.query || args.category || 'top')})`);
      } else if (name === 'fetch_live_weather') {
        badgeCollector.push(`Live Weather (${String(args.city || 'City')})`);
      } else if (name === 'fetch_live_markets') {
        badgeCollector.push(`Live Markets & FX`);
      } else if (name === 'fetch_live_knowledge') {
        badgeCollector.push(`Live World Info (${String(args.query || 'topic')})`);
      }
    },
    [
      addMemory,
      addPlan,
      addProductivity,
      addReminder,
      handleRunPlan,
      state.preferences,
      updatePreferences,
    ]
  );

  const isImageGenPrompt = (text: string): boolean => {
    const lower = text.trim().toLowerCase();
    return [
      'generate image',
      'generate an image',
      'generate photo',
      'generate a photo',
      'create image',
      'create an image',
      'create photo',
      'create a photo',
      'make an image',
      'make image',
      'make a photo',
      'make a picture',
      'draw a ',
      'draw me ',
      'photo banao',
      'image banao',
      'tasveer banao',
      'pic banao',
      'picture banao',
      'photo bnao',
      'photo generate',
      'image generate',
    ].some((t) => lower.includes(t));
  };

  const handleGenerateImage = useCallback(
    async (prompt: string) => {
      const clean = prompt.trim();
      if (!clean) return;
      const userMsg: ChatMessage = {
        id: `msg-u-${Date.now()}`,
        role: 'user',
        text: clean,
        timestamp: new Date().toISOString(),
        toolBadges: ['Photo Generator'],
      };
      const assistantId = `msg-img-${Date.now()}`;
      const placeholderMsg: ChatMessage = {
        id: assistantId,
        role: 'assistant',
        text: 'Generating photo in chat…',
        timestamp: new Date().toISOString(),
        toolBadges: ['Photo Generator'],
      };
      setMessages((prev) => [...prev, userMsg, placeholderMsg]);
      setOrbState('thinking');

      try {
        const result = await generateChatImage(clean);
        setMessages((prev) =>
          prev.map((m) =>
            m.id === assistantId
              ? {
                  ...m,
                  text: result.caption,
                  generatedImage: result.imageUrl,
                  toolBadges: ['Generated Photo'],
                }
              : m
          )
        );
      } catch (err) {
        const message = err instanceof Error ? err.message : 'Unable to generate image right now.';
        setMessages((prev) =>
          prev.map((m) => (m.id === assistantId ? { ...m, text: message, error: true } : m))
        );
      } finally {
        setOrbState('idle');
      }
    },
    [setMessages]
  );

  const handleSendChat = useCallback(
    async (text: string, imageBase64?: string, attachments?: ChatAttachment[]) => {
      const hasMedia = Boolean(imageBase64) || Boolean(attachments && attachments.length > 0);
      if (!hasMedia && isImageGenPrompt(text)) {
        await handleGenerateImage(text);
        return;
      }

      // Keep persisted message metadata lightweight (no huge base64 video payloads in localStorage)
      const persistedAttachments: ChatAttachment[] | undefined =
        attachments && attachments.length > 0
          ? attachments.map((a) => ({
              kind: a.kind,
              name: a.name,
              mimeType: a.mimeType,
              sizeBytes: a.sizeBytes,
              previewUrl: a.kind === 'image' ? a.previewUrl : a.previewUrl,
            }))
          : undefined;

      const userMsg: ChatMessage = {
        id: `msg-u-${Date.now()}`,
        role: 'user',
        text,
        timestamp: new Date().toISOString(),
        imagePreview: imageBase64,
        attachments: persistedAttachments,
      };
      const assistantId = `msg-a-${Date.now()}`;
      const placeholderMsg: ChatMessage = {
        id: assistantId,
        role: 'assistant',
        text: '',
        timestamp: new Date().toISOString(),
      };

      setMessages((prev) => [...prev, userMsg, placeholderMsg]);
      setOrbState('thinking');

      const controller = new AbortController();
      chatAbortRef.current = controller;

      let accText = '';
      const badges: string[] = [];
      const extra: {
        draft?: ReturnType<typeof buildDraftFromTool>;
        workspaceDraft?: WorkspaceActionDraft;
        appLaunch?: LaunchedAppAction;
        planId?: string;
      } = {};
      let citations: Array<{ url: string; title?: string }> = [];

      try {
        await streamAssistantReply({
          message: text,
          imageBase64,
          attachments,
          history: state.messages,
          mode: 'chat',
          memories: state.memories,
          preferences: state.preferences,
          reminders: state.reminders,
          tasks: state.productivity,
          googleAccessToken: googleToken,
          signal: controller.signal,
          onDelta: (chunk) => {
            accText += chunk;
            setMessages((prev) =>
              prev.map((m) => (m.id === assistantId ? { ...m, text: accText } : m))
            );
          },
          onToolAction: (action) => {
            setOrbState('acting');
            applyToolAction(action, badges, extra);
            setMessages((prev) =>
              prev.map((m) =>
                m.id === assistantId
                  ? {
                      ...m,
                      toolBadges: [...badges],
                      draft: extra.draft,
                      workspaceDraft: extra.workspaceDraft,
                      appLaunch: extra.appLaunch,
                      planId: extra.planId,
                    }
                  : m
              )
            );
          },
          onCitations: (c) => {
            citations = c;
            setMessages((prev) =>
              prev.map((m) => (m.id === assistantId ? { ...m, citations } : m))
            );
          },
        });
      } catch (err) {
        if ((err as Error).name !== 'AbortError') {
          const message = err instanceof Error ? err.message : 'Unable to reach Gemini.';
          setMessages((prev) =>
            prev.map((m) => (m.id === assistantId ? { ...m, text: message, error: true } : m))
          );
        }
      } finally {
        setOrbState('idle');
        chatAbortRef.current = null;
      }
    },
    [
      applyToolAction,
      googleToken,
      handleGenerateImage,
      setMessages,
      state.memories,
      state.messages,
      state.preferences,
      state.productivity,
      state.reminders,
    ]
  );

  const handleVoiceUtterance = useCallback(
    async (
      text: string,
      signal: AbortSignal,
      onToken: (full: string) => void,
      imageBase64?: string
    ): Promise<string> => {
      const userMsg: ChatMessage = {
        id: `msg-vu-${Date.now()}`,
        role: 'user',
        text,
        timestamp: new Date().toISOString(),
        imagePreview: imageBase64,
      };
      setMessages((prev) => [...prev, userMsg]);

      let acc = '';
      const badges: string[] = [];
      const extra: {
        draft?: ReturnType<typeof buildDraftFromTool>;
        workspaceDraft?: WorkspaceActionDraft;
        appLaunch?: LaunchedAppAction;
        planId?: string;
      } = {};

      await streamAssistantReply({
        message: text,
        imageBase64,
        history: state.messages,
        mode: 'voice',
        memories: state.memories,
        preferences: state.preferences,
        reminders: state.reminders,
        tasks: state.productivity,
        googleAccessToken: googleToken,
        signal,
        onDelta: (chunk) => {
          acc += chunk;
          onToken(acc);
        },
        onToolAction: (action) => {
          setOrbState('acting');
          applyToolAction(action, badges, extra);
          if (extra.workspaceDraft) {
            setPendingVoiceWorkspaceAction(extra.workspaceDraft);
          }
        },
        onCitations: () => {},
      });

      const assistantMsg: ChatMessage = {
        id: `msg-va-${Date.now()}`,
        role: 'assistant',
        text: acc,
        timestamp: new Date().toISOString(),
        toolBadges: badges.length > 0 ? badges : undefined,
        draft: extra.draft,
        workspaceDraft: extra.workspaceDraft,
        appLaunch: extra.appLaunch,
        planId: extra.planId,
      };
      setMessages((prev) => [...prev, assistantMsg]);
      return acc;
    },
    [
      applyToolAction,
      googleToken,
      setMessages,
      state.memories,
      state.messages,
      state.preferences,
      state.productivity,
      state.reminders,
    ]
  );

  const handleConfirmDraft = (msgId: string) => {
    const target = state.messages.find((m) => m.id === msgId)?.draft;
    if (target) {
      if (target.channel === 'call') {
        window.location.href = `tel:${encodeURIComponent(target.recipient)}`;
      } else if (target.channel === 'whatsapp') {
        window.location.href = `https://wa.me/?text=${encodeURIComponent(target.body)}`;
      } else {
        window.location.href = `sms:${encodeURIComponent(target.recipient)}?body=${encodeURIComponent(target.body)}`;
      }
    }
    setMessages((prev) =>
      prev.map((m) =>
        m.id === msgId && m.draft ? { ...m, draft: { ...m.draft, status: 'confirmed' } } : m
      )
    );
  };

  const handleCancelDraft = (msgId: string) => {
    setMessages((prev) =>
      prev.map((m) =>
        m.id === msgId && m.draft ? { ...m, draft: { ...m.draft, status: 'cancelled' } } : m
      )
    );
  };

  const handleConfirmWorkspaceDraft = async (msgId: string) => {
    const draft = state.messages.find((m) => m.id === msgId)?.workspaceDraft;
    if (!draft) return;
    try {
      const resultText = await executeWorkspaceActionDraft(draft);
      setMessages((prev) =>
        prev.map((m) =>
          m.id === msgId && m.workspaceDraft
            ? {
                ...m,
                workspaceDraft: { ...m.workspaceDraft, status: 'confirmed', resultText },
              }
            : m
        )
      );
      setActiveReminderToast(resultText);
    } catch (err) {
      if (err instanceof WorkspaceAuthError) {
        handleAuth401();
      }
      const errorText = err instanceof Error ? err.message : 'Workspace action failed.';
      setMessages((prev) =>
        prev.map((m) =>
          m.id === msgId && m.workspaceDraft
            ? { ...m, workspaceDraft: { ...m.workspaceDraft, errorText } }
            : m
        )
      );
    }
  };

  const handleCancelWorkspaceDraft = (msgId: string) => {
    setMessages((prev) =>
      prev.map((m) =>
        m.id === msgId && m.workspaceDraft
          ? { ...m, workspaceDraft: { ...m.workspaceDraft, status: 'cancelled' } }
          : m
      )
    );
  };

  const runProactiveCheck = async () => {
    setProactiveLoading(true);
    try {
      const res = await fetch('/api/proactive', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          context: {
            memories: state.memories,
            preferences: state.preferences,
            reminders: state.reminders,
            tasks: state.productivity,
          },
        }),
      });
      const data = await res.json();
      setProactiveMessage(
        data.suggestion || 'No unfinished projects or urgent reminders need attention right now.'
      );
    } catch {
      setProactiveMessage('Unable to run proactive check right now.');
    } finally {
      setProactiveLoading(false);
    }
  };

  const internalNav = [
    { id: 'diagrams' as AppScreen, label: 'Diagrams & 3D Workshop', icon: GitBranch },
    { id: 'live' as AppScreen, label: 'Live News & World Intel', icon: Globe },
    { id: 'workspace' as AppScreen, label: 'Google Apps Hub (9 Apps)', icon: Cloud },
    { id: 'memory' as AppScreen, label: 'Memories & Learning', icon: Brain },
    { id: 'productivity' as AppScreen, label: 'AI Activity & Reminders', icon: Bell },
    { id: 'settings' as AppScreen, label: 'Settings & Privacy', icon: Settings },
    { id: 'android' as AppScreen, label: 'Android Project & APK', icon: FolderCode },
  ];

  const renderMobileContent = () => {
    if (screen === 'voice') {
      return (
        <VoiceSessionView
          orbState={orbState}
          setOrbState={setOrbState}
          preferences={state.preferences}
          memories={state.memories}
          reminders={state.reminders}
          tasks={state.productivity}
          googleAccessToken={googleToken}
          onChangeLanguage={(lang) => updatePreferences({ preferredLanguage: lang })}
          onChangeAiVoice={(voice) =>
            updatePreferences({
              aiVoicePreset: voice,
              voiceGender: voice === 'Charon' ? 'male' : 'female',
            })
          }
          onLiveToolAction={(action) => {
            const badges: string[] = [];
            const extra: {
              draft?: ReturnType<typeof buildDraftFromTool>;
              workspaceDraft?: WorkspaceActionDraft;
              planId?: string;
            } = {};
            applyToolAction(action, badges, extra);
            if (extra.workspaceDraft) {
              setPendingVoiceWorkspaceAction(extra.workspaceDraft);
            }
          }}
          onRecordVoiceTurn={(role, text) => {
            setMessages((prev) => [
              ...prev,
              {
                id: `msg-live-${Date.now()}-${Math.random().toString(36).slice(2, 5)}`,
                role,
                text,
                timestamp: new Date().toISOString(),
              },
            ]);
          }}
          onSendUtterance={handleVoiceUtterance}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'chat') {
      return (
        <ChatView
          messages={state.messages}
          orbState={orbState}
          plans={state.plans}
          preferredLanguage={state.preferences.preferredLanguage}
          onChangeLanguage={(lang) => updatePreferences({ preferredLanguage: lang })}
          onSendMessage={handleSendChat}
          onGenerateImage={handleGenerateImage}
          onStopGenerating={() => chatAbortRef.current?.abort()}
          onConfirmDraft={handleConfirmDraft}
          onCancelDraft={handleCancelDraft}
          onConfirmWorkspaceDraft={handleConfirmWorkspaceDraft}
          onCancelWorkspaceDraft={handleCancelWorkspaceDraft}
          onOpenPlan={() => setScreen('productivity')}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'live') {
      return (
        <LiveIntelView
          onAskAssistant={(prompt) => {
            setScreen('chat');
            void handleSendChat(prompt);
          }}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'workspace') {
      return (
        <GoogleAppsView
          user={googleUser}
          token={googleToken}
          isCheckingAuth={isCheckingAuth}
          needsAuth={needsAuth}
          isLoggingIn={isLoggingIn}
          authNotice={authNotice}
          onLogin={handleGoogleLogin}
          onLogout={handleGoogleLogout}
          onAuth401={handleAuth401}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'memory') {
      return (
        <MemoryPreferencesView
          memories={state.memories}
          preferences={state.preferences}
          onAddMemory={addMemory}
          onUpdateMemory={updateMemory}
          onDeleteMemory={deleteMemory}
          onUpdatePreferences={updatePreferences}
          onResetPreferences={resetPreferences}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'productivity' || screen === 'planner') {
      return (
        <ProductivityRemindersView
          reminders={state.reminders}
          productivity={state.productivity}
          plans={state.plans}
          proactiveMessage={proactiveMessage}
          proactiveLoading={proactiveLoading}
          onToggleReminder={toggleReminder}
          onDeleteReminder={deleteReminder}
          onToggleProductivity={toggleProductivity}
          onDeleteProductivity={deleteProductivity}
          onCancelPlan={(id) =>
            updatePlan(id, (p) => ({
              ...p,
              status: 'cancelled',
              steps: p.steps.map((s) => (s.status === 'done' ? s : { ...s, status: 'cancelled' })),
            }))
          }
          onRunProactiveCheck={runProactiveCheck}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'settings') {
      return (
        <SettingsView
          preferences={state.preferences}
          onUpdatePreferences={updatePreferences}
          onClearAllData={clearAllData}
          onBackHome={() => setScreen('home')}
        />
      );
    }
    if (screen === 'diagrams') {
      return <DiagramWorkshopView onBackHome={() => setScreen('home')} />;
    }
    if (screen === 'android') {
      return <AndroidProjectExplorer onBackHome={() => setScreen('home')} />;
    }

    // MODULE 03 — Minimalist Stonic-Inspired Initial Home Screen
    // Contains ONLY two main buttons: 1. VOICE  2. CHAT
    return (
      <div className="relative flex flex-col h-full justify-between px-5 pt-3 pb-7 bg-[radial-gradient(circle_at_50%_36%,rgba(20,184,166,0.16),rgba(4,8,10,0.98)_62%)]">
        {/* Compact Top Bar (<= 52px) */}
        <header className="flex items-center justify-between h-12 shrink-0">
          <span className="font-display text-base font-bold tracking-tight text-emerald-50">
            JUNAID AI
          </span>
          <button
            type="button"
            onClick={() => setDrawerOpen(true)}
            aria-label="Open Assistant Modules"
            className="min-h-[44px] min-w-[44px] rounded-xl bg-[#0B1510]/85 border border-emerald-500/20 text-emerald-200 hover:border-emerald-400/45 flex items-center justify-center transition-colors cursor-pointer"
          >
            <Menu className="w-5 h-5" />
          </button>
        </header>

        {/* Centerpiece Live Ethereal Character + Tactile Green FEMALE | MALE Toggle */}
        <main className="flex-1 flex flex-col items-center justify-center gap-3">
          <StonicOrb
            state={orbState}
            size="lg"
            voiceGender={state.preferences.voiceGender === 'male' ? 'male' : 'female'}
            onChangeVoiceGender={(g) =>
              updatePreferences({
                voiceGender: g,
                aiVoicePreset: g === 'male' ? 'Charon' : 'Kore',
              })
            }
            showGenderToggle
          />
          <p className="text-xs text-cyan-100/65 text-center max-w-[260px]">
            An emotional companion that lives inside your mobile.
          </p>
        </main>

        {/* ONLY Two Primary Home Buttons: VOICE & CHAT */}
        <div className="grid grid-cols-2 gap-3.5 shrink-0">
          <button
            type="button"
            onClick={() => setScreen('voice')}
            className="min-h-[60px] bg-emerald-500 hover:bg-emerald-400 active:scale-[0.98] text-[#031009] font-display font-bold text-sm tracking-wider uppercase stonic-chamfer-sm flex items-center justify-center gap-2.5 shadow-[0_0_28px_rgba(16,185,129,0.3)] transition-all cursor-pointer"
          >
            <Mic className="w-5 h-5" />
            <span>VOICE</span>
          </button>

          <button
            type="button"
            onClick={() => setScreen('chat')}
            className="min-h-[60px] bg-[#0B1711] hover:bg-[#102219] active:scale-[0.98] border border-emerald-500/40 text-emerald-50 font-display font-bold text-sm tracking-wider uppercase stonic-chamfer-sm flex items-center justify-center gap-2.5 transition-all cursor-pointer"
          >
            <MessageSquare className="w-5 h-5 text-emerald-400" />
            <span>CHAT</span>
          </button>
        </div>
      </div>
    );
  };

  return (
    <div className="min-h-[100dvh] w-full bg-[#040806] text-emerald-50 flex flex-col lg:flex-row">
      <OfflineIndicator />

      {/* Mobile-Sized Stonic AI Interface (Full viewport on mobile, clean left column on desktop) */}
      <div className="relative w-full lg:w-[420px] xl:w-[440px] h-[100dvh] shrink-0 lg:border-r lg:border-emerald-500/15 bg-[#040806] overflow-hidden">
        {activeReminderToast && (
          <div className="absolute top-3 left-3 right-3 z-50 p-3 rounded-xl bg-emerald-950/95 border border-emerald-400/50 text-xs text-emerald-50 flex items-center justify-between shadow-lg">
            <span>{activeReminderToast}</span>
            <button
              type="button"
              onClick={() => setActiveReminderToast(null)}
              className="text-emerald-300 font-semibold ml-3 cursor-pointer"
            >
              Dismiss
            </button>
          </div>
        )}

        {renderMobileContent()}

        {/* Explicit Voice Google Workspace Mutation Confirmation Modal */}
        {pendingVoiceWorkspaceAction && (
          <div className="absolute inset-0 z-[65] bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
            <div className="w-full max-w-sm rounded-2xl bg-[#07110C] border border-emerald-500/35 p-5 space-y-4 shadow-2xl">
              <div className="font-display text-sm font-bold text-emerald-50">
                Confirm Google Apps Action
              </div>
              <p className="text-xs text-emerald-200/85 leading-relaxed">
                {pendingVoiceWorkspaceAction.summary}
              </p>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={voiceWorkspaceBusy}
                  onClick={async () => {
                    setVoiceWorkspaceBusy(true);
                    try {
                      const doneMsg = await executeWorkspaceActionDraft(pendingVoiceWorkspaceAction);
                      setActiveReminderToast(doneMsg);
                      setPendingVoiceWorkspaceAction(null);
                    } catch (err) {
                      if (err instanceof WorkspaceAuthError) handleAuth401();
                      setActiveReminderToast(
                        err instanceof Error ? err.message : 'Workspace action failed.'
                      );
                    } finally {
                      setVoiceWorkspaceBusy(false);
                    }
                  }}
                  className="flex-1 min-h-[42px] rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold cursor-pointer"
                >
                  {voiceWorkspaceBusy ? 'Working…' : 'Confirm & Execute'}
                </button>
                <button
                  type="button"
                  disabled={voiceWorkspaceBusy}
                  onClick={() => setPendingVoiceWorkspaceAction(null)}
                  className="min-h-[42px] px-4 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-xs text-emerald-200 cursor-pointer"
                >
                  Cancel
                </button>
              </div>
            </div>
          </div>
        )}

        {/* Internal Modules Sheet / Drawer */}
        {drawerOpen && (
          <div className="absolute inset-0 z-50 bg-black/70 backdrop-blur-sm flex justify-end">
            <div className="w-[82%] max-w-[320px] h-full bg-[#060E0A] border-l border-emerald-500/20 flex flex-col p-4">
              <div className="flex items-center justify-between pb-3 border-b border-emerald-500/15">
                <span className="font-display text-sm font-semibold text-emerald-100">
                  JUNAID AI Modules
                </span>
                <button
                  type="button"
                  onClick={() => setDrawerOpen(false)}
                  aria-label="Close Menu"
                  className="min-h-[44px] min-w-[44px] rounded-xl text-emerald-300 flex items-center justify-center cursor-pointer"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>

              <div className="flex-1 overflow-y-auto py-3 space-y-1.5">
                {internalNav.map((item) => {
                  const Icon = item.icon;
                  return (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => {
                        setScreen(item.id);
                        setDrawerOpen(false);
                      }}
                      className="w-full min-h-[48px] px-3.5 rounded-xl bg-[#0B1510]/80 hover:bg-[#102018] border border-emerald-500/15 text-left flex items-center justify-between gap-2 text-sm text-emerald-100 transition-colors cursor-pointer"
                    >
                      <span className="flex items-center gap-3 min-w-0">
                        <Icon className="w-4 h-4 text-emerald-400 shrink-0" />
                        <span className="truncate">{item.label}</span>
                      </span>
                      {item.id === 'workspace' && (
                        <span
                          className={`text-[10px] px-1.5 py-0.5 rounded-md font-semibold shrink-0 ${
                            googleToken
                              ? 'bg-emerald-500/20 text-emerald-300'
                              : 'bg-emerald-950 text-emerald-400/80'
                          }`}
                        >
                          {googleToken ? 'On' : 'Link'}
                        </span>
                      )}
                    </button>
                  );
                })}
              </div>

              <div className="pt-3 border-t border-emerald-500/15 space-y-2.5">
                <PWAInstallButton compact />
                <div className="text-[11px] text-emerald-400/75">
                  Stonic Mobile Edition · PWA + Android 10+ Ready
                </div>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Desktop Companion Workspace (prevents desert-island collapse on large screens) */}
      <div className="hidden lg:flex flex-1 flex-col h-[100dvh] min-w-0 bg-[#050B08]">
        <AndroidProjectExplorer embedded />
      </div>
    </div>
  );
}
