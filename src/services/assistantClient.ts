import type {
  AdaptivePreferences,
  ChatAttachment,
  ChatMessage,
  CommunicationDraft,
  MemoryItem,
  ProductivityItem,
  ReminderItem,
  TaskPlan,
  WorkspaceActionDraft,
  WorkspaceMutationKind,
} from '../types';

export interface StreamAssistantParams {
  message: string;
  history: ChatMessage[];
  mode: 'voice' | 'chat';
  memories: MemoryItem[];
  preferences: AdaptivePreferences;
  reminders: ReminderItem[];
  tasks: ProductivityItem[];
  googleAccessToken?: string | null;
  imageBase64?: string | null;
  attachments?: ChatAttachment[];
  signal?: AbortSignal;
  onDelta: (chunk: string) => void;
  onToolAction: (action: { name: string; args: Record<string, unknown> }) => void;
  onCitations: (citations: Array<{ url: string; title?: string }>) => void;
}

export async function streamAssistantReply(params: StreamAssistantParams): Promise<void> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (params.googleAccessToken) {
    headers.Authorization = `Bearer ${params.googleAccessToken}`;
  }

  const outboundAttachments = (params.attachments ?? [])
    .filter((a) => a.kind !== 'generated_image')
    .map((a) => ({
      kind: a.kind,
      name: a.name,
      mimeType: a.mimeType,
      dataBase64: a.dataBase64,
      textContent: a.textContent,
    }));

  const res = await fetch('/api/chat/stream', {
    method: 'POST',
    headers,
    signal: params.signal,
    body: JSON.stringify({
      message: params.message,
      history: params.history.map((m) => ({ role: m.role, text: m.text })),
      imageBase64: params.imageBase64 || undefined,
      attachments: outboundAttachments.length > 0 ? outboundAttachments : undefined,
      context: {
        mode: params.mode,
        voiceGender: params.preferences.voiceGender === 'male' ? 'male' : 'female',
        responseSpeed: params.preferences.responseSpeed || 'fast',
        workspaceConnected: Boolean(params.googleAccessToken),
        languageHint:
          params.preferences.preferredLanguage === 'Auto'
            ? undefined
            : params.preferences.preferredLanguage,
        memories: params.memories.map((m) => ({
          category: m.category,
          title: m.title,
          content: m.content,
        })),
        preferences: {
          preferredLanguage: params.preferences.preferredLanguage,
          responseLength: params.preferences.responseLength,
          communicationTone: params.preferences.communicationTone,
          voiceGender: params.preferences.voiceGender === 'male' ? 'male' : 'female',
        },
        reminders: params.reminders.map((r) => ({
          title: r.title,
          dueAt: r.dueAt,
          completed: r.completed,
        })),
        tasks: params.tasks.map((t) => ({
          kind: t.kind,
          title: t.title,
          done: t.done,
        })),
      },
    }),
  });

  if (!res.ok || !res.body) {
    throw new Error(`Server error (${res.status})`);
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    const parts = buffer.split('\n\n');
    buffer = parts.pop() ?? '';

    for (const part of parts) {
      const lines = part.split('\n');
      let eventName = 'message';
      let dataLine = '';
      for (const line of lines) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim();
        } else if (line.startsWith('data:')) {
          dataLine += line.slice(5).trim();
        }
      }
      if (!dataLine) continue;
      const payload = JSON.parse(dataLine);
      if (eventName === 'delta' && payload.text) {
        params.onDelta(payload.text);
      } else if (eventName === 'tool_action') {
        params.onToolAction({ name: payload.name, args: payload.args ?? {} });
      } else if (eventName === 'citations' && Array.isArray(payload.citations)) {
        params.onCitations(payload.citations);
      } else if (eventName === 'error') {
        throw new Error(payload.message || 'Gemini request failed.');
      }
    }
  }
}

export function buildDraftFromTool(args: Record<string, unknown>): CommunicationDraft {
  const rawChannel = String(args.channel ?? 'sms').toLowerCase();
  const channel: CommunicationDraft['channel'] =
    rawChannel === 'whatsapp' ? 'whatsapp' : rawChannel === 'call' ? 'call' : 'sms';
  return {
    id: `draft-${Date.now()}`,
    channel,
    recipient: String(args.recipient ?? ''),
    body: String(args.body ?? ''),
    status: 'pending_confirmation',
  };
}

const VALID_MUTATIONS: WorkspaceMutationKind[] = [
  'send_email',
  'create_calendar_event',
  'delete_calendar_event',
  'create_google_task',
  'create_google_doc',
  'create_google_sheet',
  'delete_drive_file',
];

export function buildWorkspaceDraftFromTool(args: Record<string, unknown>): WorkspaceActionDraft {
  const rawAction = String(args.action ?? 'create_google_task') as WorkspaceMutationKind;
  const action: WorkspaceMutationKind = VALID_MUTATIONS.includes(rawAction)
    ? rawAction
    : 'create_google_task';
  const payload: Record<string, string> = {};
  for (const [k, v] of Object.entries(args)) {
    if (v !== undefined && v !== null) payload[k] = String(v);
  }
  return {
    id: `ws-${Date.now()}`,
    action,
    summary: String(args.summary ?? `Execute ${action.replace(/_/g, ' ')}`),
    payload,
    status: 'pending_confirmation',
  };
}

export function computeDueIso(args: Record<string, unknown>): string {
  if (args.dueIso && typeof args.dueIso === 'string') {
    const parsed = new Date(args.dueIso);
    if (!Number.isNaN(parsed.getTime())) return parsed.toISOString();
  }
  const mins = Number(args.delayMinutes ?? 5);
  return new Date(Date.now() + Math.max(1, mins) * 60_000).toISOString();
}

export function extractPlanPayload(args: Record<string, unknown>): {
  goal: string;
  steps: string[];
  requiresConfirmation: boolean;
} {
  return {
    goal: String(args.goal ?? 'Device Task Plan'),
    steps: Array.isArray(args.steps) ? args.steps.map(String) : ['Inspect screen', 'Verify state'],
    requiresConfirmation: Boolean(args.requiresConfirmation ?? true),
  };
}

export function planSummaryToPlan(p: TaskPlan): string {
  return `${p.goal} (${p.steps.length} steps)`;
}

export async function generateChatImage(
  prompt: string,
  aspectRatio: string = '1:1'
): Promise<{ imageUrl: string; caption: string; mimeType: string }> {
  const res = await fetch('/api/images/generate', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ prompt, aspectRatio }),
  });
  const data = (await res.json().catch(() => ({}))) as {
    imageUrl?: string;
    caption?: string;
    mimeType?: string;
    message?: string;
  };
  if (!res.ok || !data.imageUrl) {
    throw new Error(data.message || `Image generation failed (${res.status}).`);
  }
  return {
    imageUrl: data.imageUrl,
    caption: data.caption || 'Ji Boss, aapki photo taiyaar hai.',
    mimeType: data.mimeType || 'image/png',
  };
}
