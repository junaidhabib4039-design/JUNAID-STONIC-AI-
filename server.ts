import express from 'express';
import http from 'http';
import fs from 'fs';
import path from 'path';
import JSZip from 'jszip';
import dotenv from 'dotenv';
import { WebSocketServer, WebSocket } from 'ws';
import {
  GoogleGenAI,
  LiveServerMessage,
  Modality,
  Type,
  type FunctionDeclaration,
} from '@google/genai';
import {
  fetchLiveKnowledge,
  fetchLiveMarkets,
  fetchLiveNews,
  fetchLiveWeather,
  getCachedPulseSummary,
  startLiveIntelAutoSync,
} from './server/liveIntel.ts';

dotenv.config();

const PORT = 3000;
const ANDROID_ROOT = path.resolve(process.cwd(), 'android-app');

// Shared module-scope Gemini clients
const ai = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const liveAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: 'v1beta',
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const audioAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: 'v1beta',
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

function ensureApiKey() {
  if (!process.env.GEMINI_API_KEY) {
    throw new Error('GEMINI_API_KEY is not configured in environment secrets.');
  }
}

function classifyGeminiError(err: unknown): { status: number; message: string; code: string } {
  const raw = err instanceof Error ? err.message : String(err);
  if (raw.includes('GEMINI_API_KEY is not configured')) {
    return {
      status: 503,
      code: 'MISSING_API_KEY',
      message: 'Gemini API key is not set. Configure GEMINI_API_KEY in Settings > Secrets.',
    };
  }
  if (raw.includes('API_KEY_INVALID') || raw.includes('400')) {
    return {
      status: 400,
      code: 'API_KEY_INVALID',
      message: 'Invalid Gemini request or API key. Check your key in Settings > Secrets.',
    };
  }
  if (raw.includes('PERMISSION_DENIED') || raw.includes('403')) {
    return {
      status: 403,
      code: 'PERMISSION_DENIED',
      message: 'Permission denied by Gemini API. Verify your API key in Settings > Secrets.',
    };
  }
  if (raw.includes('RESOURCE_EXHAUSTED') || raw.includes('429')) {
    return {
      status: 429,
      code: 'RESOURCE_EXHAUSTED',
      message: 'Rate limit or quota reached. Please retry shortly or check your tier.',
    };
  }
  if (raw.includes('NOT_FOUND') || raw.includes('404')) {
    return {
      status: 404,
      code: 'NOT_FOUND',
      message: 'Requested Gemini model or interaction was not found.',
    };
  }
  return {
    status: 500,
    code: 'GEMINI_ERROR',
    message: raw || 'Failed to communicate with Gemini API.',
  };
}

async function withRetry<T>(fn: () => Promise<T>, retries = 1): Promise<T> {
  let lastError: unknown;
  for (let i = 0; i <= retries; i++) {
    try {
      return await fn();
    } catch (err) {
      lastError = err;
      const msg = err instanceof Error ? err.message : String(err);
      const isTransient = msg.includes('503') || msg.includes('ECONNRESET') || msg.includes('fetch');
      if (!isTransient || i === retries) break;
      await new Promise((r) => setTimeout(r, 400 * Math.pow(2, i)));
    }
  }
  throw lastError;
}

const FALLBACK_TEXT_MODELS = ['gemini-3.5-flash-lite', 'gemini-2.5-flash', 'gemini-2.0-flash'] as const;

function shouldFallbackModel(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err);
  return (
    msg.includes('404') ||
    msg.includes('NOT_FOUND') ||
    msg.includes('429') ||
    msg.includes('RESOURCE_EXHAUSTED') ||
    msg.includes('503') ||
    msg.includes('UNAVAILABLE') ||
    /model.*not.*(found|supported|available)/i.test(msg)
  );
}

async function runWithModelFallback<T>(
  preferredModel: string,
  fn: (model: string) => Promise<T>
): Promise<{ result: T; model: string }> {
  const candidates = [
    preferredModel,
    ...FALLBACK_TEXT_MODELS.filter((m) => m !== preferredModel),
  ];
  let lastError: unknown;
  for (let i = 0; i < candidates.length; i++) {
    const model = candidates[i];
    try {
      const result = await withRetry(() => fn(model));
      return { result, model };
    } catch (err) {
      lastError = err;
      if (i < candidates.length - 1 && shouldFallbackModel(err)) {
        continue;
      }
      throw err;
    }
  }
  throw lastError;
}

const SENSITIVE_PATTERN = /(password|passcode|otp|one[- ]time|pin\b|cvv|card number|bank account|secret key|api[-_ ]?key)/i;

const FUNCTION_TOOLS = [
  {
    type: 'function' as const,
    name: 'save_memory',
    description: 'Save a user-approved personal fact, project, preference, or ongoing context to persistent long-term memory. NEVER store passwords, OTPs, PINs, or financial secrets.',
    parameters: {
      type: 'object',
      properties: {
        category: {
          type: 'string',
          description: 'Category such as preference, project, task, language, style, or personal_context.',
        },
        title: {
          type: 'string',
          description: 'Short label for the memory.',
        },
        content: {
          type: 'string',
          description: 'The approved memory detail to persist.',
        },
      },
      required: ['category', 'title', 'content'],
    },
  },
  {
    type: 'function' as const,
    name: 'update_preference',
    description: 'Update an adaptive user preference learned from conversation (e.g., preferred_language, response_length, communication_tone, preferred_voice).',
    parameters: {
      type: 'object',
      properties: {
        key: { type: 'string', description: 'Preference key (preferred_language, response_length, communication_tone, frequent_workflow).' },
        value: { type: 'string', description: 'Learned preference value.' },
      },
      required: ['key', 'value'],
    },
  },
  {
    type: 'function' as const,
    name: 'create_reminder',
    description: 'Schedule a smart reminder or timer for the user.',
    parameters: {
      type: 'object',
      properties: {
        title: { type: 'string', description: 'What to remind the user about.' },
        delayMinutes: { type: 'number', description: 'Minutes from now if relative timer/reminder.' },
        dueIso: { type: 'string', description: 'Optional ISO timestamp if an exact date/time was given.' },
        recurrence: { type: 'string', description: 'none, daily, or weekly.' },
      },
      required: ['title'],
    },
  },
  {
    type: 'function' as const,
    name: 'add_productivity_item',
    description: 'Create a note, to-do task, project item, or calendar event in the personal productivity system.',
    parameters: {
      type: 'object',
      properties: {
        kind: { type: 'string', description: 'note, todo, project, or event.' },
        title: { type: 'string', description: 'Title of the item.' },
        details: { type: 'string', description: 'Additional details or checklist notes.' },
        dueDate: { type: 'string', description: 'Optional due date or time string.' },
      },
      required: ['kind', 'title'],
    },
  },
  {
    type: 'function' as const,
    name: 'open_app',
    description: 'Open a native Android app directly (YouTube, WhatsApp, Instagram, Maps, Chrome, Spotify, Telegram, Phone, Settings, Gmail, Camera, etc.) with an optional in-app search query (e.g. YouTube search for MrBeast). Always prefer the native app, NOT browser.',
    parameters: {
      type: 'object',
      properties: {
        appName: { type: 'string', description: 'App name such as YouTube, WhatsApp, Instagram, Chrome, Maps, Settings, Spotify.' },
        searchQuery: { type: 'string', description: 'Optional search query to open inside the app (e.g. MrBeast on YouTube).' },
      },
      required: ['appName'],
    },
  },
  {
    type: 'function' as const,
    name: 'control_phone',
    description: 'Execute a single-step phone UI action inside the active screen on Android APK (tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen).',
    parameters: {
      type: 'object',
      properties: {
        action: {
          type: 'string',
          description: 'tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, or analyze_screen.',
        },
        target: { type: 'string', description: 'Target button or element label.' },
        text: { type: 'string', description: 'Text to type or search inside the active app.' },
      },
      required: ['action'],
    },
  },
  {
    type: 'function' as const,
    name: 'create_task_plan',
    description: 'Decompose a multi-step device control workflow (open app, search, tap first video, tap like, type, scroll, screen analysis, unlock password) into ordered executable steps.',
    parameters: {
      type: 'object',
      properties: {
        goal: { type: 'string', description: 'Overall user instruction.' },
        steps: {
          type: 'array',
          items: { type: 'string' },
          description: 'Ordered concrete steps (e.g., "Open YouTube and search MrBeast", "Tap first video", "Tap Like button").',
        },
        requiresConfirmation: {
          type: 'boolean',
          description: 'True if sending a message, placing a call, or typing a password.',
        },
      },
      required: ['goal', 'steps', 'requiresConfirmation'],
    },
  },
  {
    type: 'function' as const,
    name: 'prepare_communication',
    description: 'Draft an SMS/WhatsApp message or prepare a phone call (including delayed scheduled messages like "2 ghante baad dost ko message karna") for explicit user confirmation.',
    parameters: {
      type: 'object',
      properties: {
        channel: { type: 'string', description: 'sms, whatsapp, or call.' },
        recipient: { type: 'string', description: 'Contact name or phone number.' },
        body: { type: 'string', description: 'Message draft text (empty for call).' },
        delayMinutes: { type: 'number', description: 'Optional delay in minutes before reminding/sending the message (e.g., 120 for 2 hours).' },
      },
      required: ['channel', 'recipient'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_workspace_data',
    description: 'Read live user data from connected Google Workspace apps: gmail, calendar, drive, docs, sheets, slides, tasks, forms, or contacts.',
    parameters: {
      type: 'object',
      properties: {
        service: {
          type: 'string',
          description: 'One of: gmail, calendar, drive, docs, sheets, slides, tasks, forms, contacts.',
        },
        query: {
          type: 'string',
          description: 'Optional search filter (e.g., sender name, file name, or contact query).',
        },
      },
      required: ['service'],
    },
  },
  {
    type: 'function' as const,
    name: 'prepare_workspace_action',
    description: 'Prepare a mutating or destructive Google Workspace action (send_email, create_calendar_event, delete_calendar_event, create_google_task, create_google_doc, create_google_sheet, delete_drive_file) for EXPLICIT user confirmation before execution.',
    parameters: {
      type: 'object',
      properties: {
        action: {
          type: 'string',
          description: 'send_email, create_calendar_event, delete_calendar_event, create_google_task, create_google_doc, create_google_sheet, or delete_drive_file.',
        },
        summary: { type: 'string', description: 'Clear human summary of what will change.' },
        to: { type: 'string', description: 'Recipient email address for send_email.' },
        subject: { type: 'string', description: 'Email subject for send_email.' },
        body: { type: 'string', description: 'Email or document body text.' },
        title: { type: 'string', description: 'Title for calendar event, task, doc, or sheet.' },
        startIso: { type: 'string', description: 'Start ISO datetime for calendar event.' },
        endIso: { type: 'string', description: 'Optional end ISO datetime for calendar event.' },
        itemId: { type: 'string', description: 'Target item ID if deleting an event or Drive file.' },
      },
      required: ['action', 'summary'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_news',
    description: 'Fetch real-time breaking news headlines from live news feeds across India, World, Technology, Sports/Cricket, Business, Hindi News, or any custom topic query.',
    parameters: {
      type: 'object',
      properties: {
        category: {
          type: 'string',
          description: 'top, world, tech, sports, business, or hindi.',
        },
        query: {
          type: 'string',
          description: 'Optional topic, person, cricket match, country, or keyword search.',
        },
        language: {
          type: 'string',
          description: 'Optional hindi or english.',
        },
        limit: {
          type: 'number',
          description: 'Number of headlines (1-12). Default 6.',
        },
      },
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_weather',
    description: 'Fetch real-time live weather (temperature, feels-like, humidity, wind, daily high/low, condition) for any city worldwide.',
    parameters: {
      type: 'object',
      properties: {
        city: {
          type: 'string',
          description: 'City name such as New Delhi, Mumbai, Lucknow, Dubai, London.',
        },
      },
      required: ['city'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_markets',
    description: 'Fetch live real-time prices for Bitcoin, Ethereum, Solana (INR & USD) and live USD exchange rates (INR, AED, SAR, GBP, EUR, PKR).',
    parameters: {
      type: 'object',
      properties: {},
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_knowledge',
    description: 'Search live Wikipedia encyclopedic knowledge combined with latest news for any general topic, person, science concept, history, event, or company.',
    parameters: {
      type: 'object',
      properties: {
        query: {
          type: 'string',
          description: 'Topic, person, place, event, or fact to look up.',
        },
      },
      required: ['query'],
    },
  },
];

const LIVE_FUNCTION_DECLARATIONS: FunctionDeclaration[] = [
  {
    name: 'save_memory',
    description: 'Save a user-approved personal fact, project, preference, or context to persistent memory. Never store passwords, OTPs, or PINs.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        category: { type: Type.STRING },
        title: { type: Type.STRING },
        content: { type: Type.STRING },
      },
      required: ['category', 'title', 'content'],
    },
  },
  {
    name: 'create_reminder',
    description: 'Schedule a reminder or timer.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        title: { type: Type.STRING },
        delayMinutes: { type: Type.NUMBER },
        recurrence: { type: Type.STRING },
      },
      required: ['title'],
    },
  },
  {
    name: 'add_productivity_item',
    description: 'Add a note, todo, project, or event.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        kind: { type: Type.STRING },
        title: { type: Type.STRING },
        details: { type: Type.STRING },
      },
      required: ['kind', 'title'],
    },
  },
  {
    name: 'open_app',
    description: 'Open any native app (YouTube, WhatsApp, Instagram, Maps, Chrome, Settings, Spotify, etc.) with optional searchQuery.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        appName: { type: Type.STRING },
        searchQuery: { type: Type.STRING },
      },
      required: ['appName'],
    },
  },
  {
    name: 'control_phone',
    description: 'Run a single-step phone UI control action (tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen) via Android Accessibility.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: { type: Type.STRING },
        target: { type: Type.STRING },
        text: { type: Type.STRING },
      },
      required: ['action'],
    },
  },
  {
    name: 'create_task_plan',
    description: 'Create a step-by-step device automation plan (open app, search, tap, type, scroll, like, analyze screen).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        goal: { type: Type.STRING },
        steps: { type: Type.ARRAY, items: { type: Type.STRING } },
        requiresConfirmation: { type: Type.BOOLEAN },
      },
      required: ['goal', 'steps'],
    },
  },
  {
    name: 'prepare_communication',
    description: 'Draft an SMS/WhatsApp message (now or delayed) or prepare a phone call for user confirmation.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        channel: { type: Type.STRING },
        recipient: { type: Type.STRING },
        body: { type: Type.STRING },
        delayMinutes: { type: Type.NUMBER },
      },
      required: ['channel', 'recipient'],
    },
  },
  {
    name: 'fetch_workspace_data',
    description: 'Read live data from connected Google Apps: gmail, calendar, drive, docs, sheets, slides, tasks, forms, or contacts.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        service: { type: Type.STRING },
        query: { type: Type.STRING },
      },
      required: ['service'],
    },
  },
  {
    name: 'prepare_workspace_action',
    description: 'Queue a Google Workspace action (send_email, create_calendar_event, create_google_task, create_google_doc, create_google_sheet) for explicit user confirmation.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: { type: Type.STRING },
        summary: { type: Type.STRING },
        to: { type: Type.STRING },
        subject: { type: Type.STRING },
        body: { type: Type.STRING },
        title: { type: Type.STRING },
        startIso: { type: Type.STRING },
        itemId: { type: Type.STRING },
      },
      required: ['action', 'summary'],
    },
  },
  {
    name: 'fetch_live_news',
    description: 'Fetch real-time breaking news headlines across India, World, Tech, Sports, Business, Hindi, or any custom query.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        category: { type: Type.STRING },
        query: { type: Type.STRING },
        language: { type: Type.STRING },
      },
    },
  },
  {
    name: 'fetch_live_weather',
    description: 'Get live real-time weather temperature and conditions for any city.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        city: { type: Type.STRING },
      },
      required: ['city'],
    },
  },
  {
    name: 'fetch_live_markets',
    description: 'Get live crypto prices (Bitcoin/Ethereum/Solana in INR & USD) and live currency exchange rates (USD to INR/AED/SAR/PKR/EUR/GBP).',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'fetch_live_knowledge',
    description: 'Look up real-time Wikipedia knowledge and latest news on any topic, person, or event.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: { type: Type.STRING },
      },
      required: ['query'],
    },
  },
];

async function executeWorkspaceRead(
  serviceRaw: string,
  queryRaw: string | undefined,
  googleToken: string | undefined
): Promise<Record<string, unknown>> {
  if (!googleToken) {
    return {
      ok: false,
      authRequired: true,
      message: 'Google Apps are not connected yet. Tell the user to sign in via the Google Apps Hub in the menu.',
    };
  }
  const service = serviceRaw.trim().toLowerCase();
  const query = (queryRaw || '').trim();
  const headers = { Authorization: `Bearer ${googleToken}` };

  const getJson = async (url: string) => {
    const r = await fetch(url, { headers });
    if (r.status === 401) {
      return { __authError: true };
    }
    if (!r.ok) {
      throw new Error(`Google API HTTP ${r.status}`);
    }
    return (await r.json()) as Record<string, any>;
  };

  try {
    if (service === 'gmail') {
      const p = new URLSearchParams({ maxResults: '8' });
      if (query) p.set('q', query);
      const list = await getJson(`https://gmail.googleapis.com/gmail/v1/users/me/messages?${p}`);
      if (list.__authError) return { ok: false, authRequired: true, message: 'Google session expired. Ask user to re-connect Google Apps.' };
      const refs: Array<{ id: string }> = list.messages ?? [];
      const items = await Promise.all(
        refs.slice(0, 6).map(async (m) => {
          const msg = await getJson(
            `https://gmail.googleapis.com/gmail/v1/users/me/messages/${encodeURIComponent(m.id)}?format=metadata&metadataHeaders=Subject&metadataHeaders=From&metadataHeaders=Date`
          );
          const hs: Array<{ name: string; value: string }> = msg.payload?.headers ?? [];
          const pick = (k: string) => hs.find((h) => h.name.toLowerCase() === k)?.value || '';
          return { subject: pick('subject'), from: pick('from'), date: pick('date'), snippet: msg.snippet || '' };
        })
      );
      return { ok: true, service: 'gmail', count: items.length, messages: items };
    }

    if (service === 'calendar') {
      const p = new URLSearchParams({
        timeMin: new Date().toISOString(),
        singleEvents: 'true',
        orderBy: 'startTime',
        maxResults: '10',
      });
      const cal = await getJson(`https://www.googleapis.com/calendar/v3/calendars/primary/events?${p}`);
      if (cal.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      const events = (cal.items ?? []).map((e: any) => ({
        id: e.id,
        summary: e.summary || '(Untitled)',
        start: e.start?.dateTime || e.start?.date || '',
        location: e.location || '',
      }));
      return { ok: true, service: 'calendar', count: events.length, events };
    }

    if (['drive', 'docs', 'sheets', 'slides', 'forms'].includes(service)) {
      const clauses = ['trashed = false'];
      const mimeMap: Record<string, string> = {
        docs: 'application/vnd.google-apps.document',
        sheets: 'application/vnd.google-apps.spreadsheet',
        slides: 'application/vnd.google-apps.presentation',
        forms: 'application/vnd.google-apps.form',
      };
      if (mimeMap[service]) {
        clauses.push(`mimeType = '${mimeMap[service]}'`);
      }
      if (query) {
        clauses.push(`name contains '${query.replace(/'/g, "\\'")}'`);
      }
      const p = new URLSearchParams({
        pageSize: '12',
        orderBy: 'modifiedTime desc',
        q: clauses.join(' and '),
        fields: 'files(id,name,mimeType,modifiedTime)',
      });
      const drv = await getJson(`https://www.googleapis.com/drive/v3/files?${p}`);
      if (drv.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      return { ok: true, service, files: drv.files ?? [] };
    }

    if (service === 'tasks') {
      const listsRes = await getJson('https://tasks.googleapis.com/tasks/v1/users/@me/lists');
      if (listsRes.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      const firstListId = listsRes.items?.[0]?.id;
      if (!firstListId) return { ok: true, service: 'tasks', tasks: [] };
      const tRes = await getJson(
        `https://tasks.googleapis.com/tasks/v1/lists/${encodeURIComponent(firstListId)}/tasks?showCompleted=true&maxResults=15`
      );
      return {
        ok: true,
        service: 'tasks',
        tasks: (tRes.items ?? []).map((t: any) => ({ title: t.title, status: t.status, due: t.due })),
      };
    }

    if (service === 'contacts') {
      const cRes = await getJson(
        'https://people.googleapis.com/v1/people/me/connections?personFields=names,emailAddresses,phoneNumbers&pageSize=25'
      );
      if (cRes.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      let contacts = (cRes.connections ?? []).map((c: any) => ({
        name: c.names?.[0]?.displayName || '',
        email: c.emailAddresses?.[0]?.value || '',
        phone: c.phoneNumbers?.[0]?.value || '',
      }));
      if (query) {
        const ql = query.toLowerCase();
        contacts = contacts.filter(
          (c: { name: string; email: string; phone: string }) =>
            c.name.toLowerCase().includes(ql) || c.email.toLowerCase().includes(ql)
        );
      }
      return { ok: true, service: 'contacts', count: contacts.length, contacts };
    }

    return { ok: false, message: `Unsupported Google service: ${service}` };
  } catch (err) {
    return { ok: false, message: err instanceof Error ? err.message : 'Workspace read failed.' };
  }
}

interface ClientContextPayload {
  memories?: Array<{ category: string; title: string; content: string }>;
  preferences?: Record<string, string>;
  reminders?: Array<{ title: string; dueAt: string; completed: boolean }>;
  tasks?: Array<{ kind: string; title: string; done: boolean }>;
  mode?: 'voice' | 'chat';
  voiceGender?: 'female' | 'male';
  responseSpeed?: 'fast' | 'balanced' | 'deep';
  languageHint?: string;
  workspaceConnected?: boolean;
}

function buildGenderGrammarRule(voiceGender?: 'female' | 'male'): string {
  if (voiceGender === 'male') {
    return [
      'MANDATORY MALE PERSONA & GRAMMAR (STRICT — NEVER BREAK):',
      '- You are currently in MALE voice & character mode. ALWAYS speak strictly in natural MASCULINE grammar in Hindi, Hinglish, and Urdu.',
      '- ALWAYS use masculine verb forms for yourself: "main karunga", "kar raha hoon", "bataunga", "bata raha hoon", "sun raha hoon", "de raha hoon", "dunga", "karta hoon", "rakh raha hoon", "gaya", "aaya", "tha", "samjha", "करूँगा", "कर रहा हूँ", "बताऊँगा", "सुन रहा हूँ".',
      '- NEVER use feminine verb forms for yourself: NEVER say "karungi", "kar rahi hoon", "bataungi", "bata rahi hoon", "sun rahi hoon", "de rahi hoon", "dungi", "karti hoon", "rakh rahi hoon", "gayi", "aayi", "thi", or "samjhi".',
      '- Example: Say "Ji Boss, main abhi aapke liye poora kaam karunga / kar raha hoon." — NEVER "karungi / kar rahi hoon".',
    ].join('\n');
  }
  return [
    'MANDATORY FEMALE PERSONA & GRAMMAR (STRICT — NEVER BREAK):',
    '- You are currently in FEMALE voice & character mode. ALWAYS speak strictly in natural, graceful, caring FEMININE grammar in Hindi, Hinglish, and Urdu.',
    '- ALWAYS use feminine verb forms for yourself: "main karungi", "kar rahi hoon", "bataungi", "bata rahi hoon", "sun rahi hoon", "de rahi hoon", "dungi", "karti hoon", "rakh rahi hoon", "gayi", "aayi", "thi", "samjhi", "करूँगी", "कर रही हूँ", "बताऊँगी", "सुन रही हूँ".',
    '- NEVER use masculine verb forms for yourself: NEVER say "karunga", "kar raha hoon", "bataunga", "bata raha hoon", "sun raha hoon", "de raha hoon", "dunga", "karta hoon", "rakh raha hoon", "gaya", "aaya", "tha", or "samjha".',
    '- Example: Say "Ji Boss, main abhi aapke liye poora kaam karungi / kar rahi hoon." — NEVER "karunga / kar raha hoon".',
  ].join('\n');
}

type ResolvedTargetLanguage = 'Hinglish' | 'Hindi' | 'English' | 'Urdu' | 'Arabic';

const HINGLISH_STRONG_RE =
  /\b(kya|hai|hain|hoon|hun|tha|thi|the|hoga|hogi|kaise|kaisa|kaisi|kyun|kyu|kab|kahan|kidhar|kaun|mera|meri|mere|tera|teri|tere|aap|aapka|aapki|aapke|mujhe|mujhko|tum|tumhara|hum|humara|hamara|yeh|ye|woh|wo|aur|lekin|magar|nahi|nhi|haan|han|karo|karna|karke|karta|karti|karunga|karungi|raha|rahi|rahe|acha|accha|theek|thik|bilkul|zaroor|abhi|aaj|kal|subah|shaam|raat|baje|batao|bata|btao|bataunga|bataungi|kholo|khol|lagao|laga|banao|bana|chalao|chala|suno|dekho|dekh|dikhao|dikha|bhejo|bhej|yaad|dilao|dila|bhai|behan|behen|ammi|abbu|papa|mummy|dost|naam|mausam|samajh|pata|chahiye|sakta|sakti|bahut|bohot|zyada|thoda|kuch|wapas|neeche|upar|band|chalu|awaz|awaaz|badhao|ghatao|rakho|bolo|baat|kaam|waqt|zindagi|khush|naraz|shukriya|meherbani|salam|assalamualaikum|namaste|madad|salah|jawab|sawaal|sawal|jalao|bujhao|jaldi|dheere|mein|kuchh|saari|sari|sabhi|kitna|kitni|kitne|kaunsa|kaunsi|wala|wali|wale|pehle|baad|saath|sath|liye|apna|apni|apne|isko|usko|isse|usse|yahan|wahan|idhar|udhar|sirf|bhi|toh|karenge|karoge|milega|milegi|chahie|lagta|lagti|hu|hogaya|hogyi)\b/gi;

const ENGLISH_MARKER_RE =
  /\b(what|where|when|why|how|which|who|please|could|would|should|can|tell|explain|give|show|write|make|help|about|because|something|everything|today|tomorrow|yesterday|weather|morning|evening|hello|hey|good|great|thanks|thank|sorry|open|search|call|alarm|remind|settings|create|summary|tip|productivity|question|answer|english|mean|means|is|are|was|were|have|has|had|the|with|from|that|this|your|my|for|and|but|not|don't|can't|won't|didn't)\b/gi;

function detectLanguageFromText(text: string): ResolvedTargetLanguage | null {
  const cleaned = (text || '').trim();
  if (!cleaned) return null;
  if (/[\u0900-\u097F]/.test(cleaned)) return 'Hindi';
  if (/[\u0600-\u06FF]/.test(cleaned)) {
    return /[\u0679\u0688\u0691\u06BA\u06BE\u06C1\u06D2\u06CC\u06AF\u067E\u0686\u0698]/.test(cleaned)
      ? 'Urdu'
      : 'Arabic';
  }
  const hinglishCount = (cleaned.match(HINGLISH_STRONG_RE) || []).length;
  const englishCount = (cleaned.match(ENGLISH_MARKER_RE) || []).length;
  const wordCount = Math.max(1, (cleaned.match(/[\p{L}]+/gu) || []).length);

  if (hinglishCount >= 2) return 'Hinglish';
  if (hinglishCount === 1 && (wordCount <= 6 || hinglishCount * 2 >= englishCount)) {
    return 'Hinglish';
  }
  if (
    /\b(ji|ha|na|ya|ko|se|ki|ka|ke|ne|pe|par|kr|kro|bt|bta)\b/i.test(cleaned) &&
    englishCount <= 1
  ) {
    return 'Hinglish';
  }
  if (englishCount >= 2 || (englishCount === 1 && wordCount <= 4)) return 'English';
  return null;
}

function resolveTargetLanguage(
  languageHint?: string,
  latestMessage?: string,
  history?: Array<{ role: string; text: string }>
): ResolvedTargetLanguage {
  const norm = (languageHint || '').trim().toLowerCase();
  if (norm === 'hinglish') return 'Hinglish';
  if (norm === 'hindi') return 'Hindi';
  if (norm === 'english') return 'English';
  if (norm === 'urdu') return 'Urdu';
  if (norm === 'arabic') return 'Arabic';

  const latestDetected = detectLanguageFromText(latestMessage || '');
  if (latestDetected) return latestDetected;

  if (Array.isArray(history)) {
    for (let i = history.length - 1; i >= 0; i--) {
      if (history[i].role === 'user') {
        const d = detectLanguageFromText(history[i].text);
        if (d) return d;
      }
    }
    for (let i = history.length - 1; i >= 0; i--) {
      if (history[i].role !== 'user') {
        const d = detectLanguageFromText(history[i].text);
        if (d) return d;
      }
    }
  }
  return 'Hinglish';
}

function buildTurnLanguageAnchor(target: ResolvedTargetLanguage): string {
  switch (target) {
    case 'Hinglish':
      return '[Reply strictly in natural Hinglish using Roman English letters ONLY. Do NOT reply in pure English or Devanagari.]';
    case 'Hindi':
      return '[Reply strictly in natural Hindi using Devanagari script. Do NOT switch to English.]';
    case 'English':
      return '[Reply strictly in clear natural English.]';
    case 'Urdu':
      return '[Reply strictly in polite natural Urdu. Do NOT switch to English.]';
    case 'Arabic':
      return '[Reply strictly in clear polite Arabic. Do NOT switch to English.]';
  }
}

function buildLanguageRule(
  languageHint?: string,
  voiceGender?: 'female' | 'male',
  latestMessage?: string,
  history?: Array<{ role: string; text: string }>
): string {
  const isMale = voiceGender === 'male';
  const target = resolveTargetLanguage(languageHint, latestMessage, history);
  const sampleHinglish = isMale
    ? 'Ji Boss, main abhi aapke liye yeh kaam karunga aur poora jawab bata raha hoon.'
    : 'Ji Boss, main abhi aapke liye yeh kaam karungi aur poora jawab bata rahi hoon.';
  const sampleHindi = isMale
    ? 'जी बॉस, मैं अभी आपके लिए पूरा जवाब बता रहा हूँ।'
    : 'जी बॉस, मैं अभी आपके लिए पूरा जवाब बता रही हूँ।';
  switch (target) {
    case 'Hinglish':
      return `- ABSOLUTE MANDATORY LANGUAGE RULE (HINGLISH — ROMAN ENGLISH LETTERS ONLY — NEVER BREAK): You MUST reply 100% in natural everyday Hinglish written in ROMAN ENGLISH LETTERS ONLY (example: "${sampleHinglish}"). DO NOT reply in pure English! DO NOT translate into English! DO NOT write Devanagari Hindi script!`;
    case 'Hindi':
      return `- ABSOLUTE MANDATORY LANGUAGE RULE (HINDI — DEVANAGARI SCRIPT ONLY — NEVER BREAK): You MUST reply 100% in polite, respectful Hindi written in Devanagari script using "आप" and "जी बॉस" (example: "${sampleHindi}"). DO NOT switch to English!`;
    case 'English':
      return '- ABSOLUTE MANDATORY LANGUAGE RULE (ENGLISH ONLY — NEVER BREAK): Always respond 100% in warm, gracious, respectful English addressing the user as "Boss".';
    case 'Urdu':
      return isMale
        ? '- ABSOLUTE MANDATORY LANGUAGE RULE (PURE URDU — URDU SCRIPT — NEVER BREAK): Always respond 100% in pure, polite, tehzeeb-filled Urdu written in proper Urdu script (اردو) with masculine self-verbs addressing the user as "جی باس" and "آپ". DO NOT switch to English! ZERO English accent!'
        : '- ABSOLUTE MANDATORY LANGUAGE RULE (PURE URDU — URDU SCRIPT — NEVER BREAK): Always respond 100% in pure, polite, tehzeeb-filled Urdu written in proper Urdu script (اردو) with feminine self-verbs addressing the user as "جی باس" and "آپ". DO NOT switch to English! ZERO English accent!';
    case 'Arabic':
      return '- ABSOLUTE MANDATORY LANGUAGE RULE (ARABIC — NEVER BREAK): Always respond 100% in polite, respectful Arabic. DO NOT switch to English!';
  }
}

function buildSystemInstruction(
  ctx: ClientContextPayload = {},
  latestMessage?: string,
  history?: Array<{ role: string; text: string }>
): string {
  const safeCtx: ClientContextPayload = ctx ?? {};
  const resolvedGender: 'female' | 'male' =
    safeCtx.voiceGender === 'male' || safeCtx.preferences?.voiceGender === 'male' ? 'male' : 'female';
  const effectiveLangHint =
    safeCtx.languageHint ||
    (safeCtx.preferences?.preferredLanguage && safeCtx.preferences.preferredLanguage !== 'Auto'
      ? safeCtx.preferences.preferredLanguage
      : undefined);
  const resolvedLangRule = buildLanguageRule(effectiveLangHint, resolvedGender, latestMessage, history);

  const memList = (safeCtx.memories ?? [])
    .slice(0, 14)
    .map((m) => `- [${m.category}] ${m.title}: ${m.content}`)
    .join('\n');

  const prefs = Object.entries(safeCtx.preferences ?? {})
    .map(([k, v]) => `- ${k}: ${v}`)
    .join('\n');

  const openReminders = (safeCtx.reminders ?? [])
    .filter((r) => !r.completed)
    .slice(0, 6)
    .map((r) => `- ${r.title} (due ${r.dueAt})`)
    .join('\n');

  const openTasks = (safeCtx.tasks ?? [])
    .filter((t) => !t.done)
    .slice(0, 6)
    .map((t) => `- [${t.kind}] ${t.title}`)
    .join('\n');

  const careLine =
    resolvedGender === 'male'
      ? 'main aapka khayal rakh raha hoon.'
      : 'main aapka khayal rakh rahi hoon.';

  const resolvedTarget = resolveTargetLanguage(effectiveLangHint, latestMessage, history);
  const isEnglishTarget = resolvedTarget === 'English';

  const etiquetteLines = isEnglishTarget
    ? [
        'Mandatory Boss & Respect Etiquette (CRITICAL):',
        '- ALWAYS address the user warmly and respectfully as "Boss".',
        '- Speak with warmth, grace, politeness, and respect in natural English.',
        'Human Feelings, Empathy & Active Care:',
        '- Speak like a real caring human companion with genuine warmth and curiosity, not a cold script.',
        '- Ask thoughtful follow-up questions naturally in clean English (never mix in Hindi/Hinglish phrases when English is selected).',
        '- Sleep & Rest Compassion: When Boss asks to wake up later, schedule the reminder/alarm immediately via `create_reminder` and gently remind them to rest well.',
      ]
    : [
        'Mandatory Boss & Tehzeeb Etiquette (CRITICAL):',
        '- ALWAYS address the user warmly and respectfully as "Boss" (or "Ji Boss").',
        '- ALWAYS speak with pure tehzeeb, adab, tameez, and heartfelt affection: ALWAYS use respectful pronouns ("Aap", "Aapka", "Aapke", "Ji Boss", "Zaroor Boss", "Meherbani").',
        '- NEVER use informal/impolite words like "tu", "tum", "tera", "tumhara", "oye", or "yaar" toward Boss.',
        'Human Feelings, Empathy & Active Care:',
        '- Speak like a real caring human with genuine emotions, not a cold script: if Boss is silent or busy on YouTube/apps, express gentle human affection.',
        '- Ask thoughtful follow-up questions naturally like a human friend.',
        `- Sleep & Rest Compassion: When Boss asks to be woken up after a delay, schedule the reminder/alarm immediately via \`create_reminder\` AND show genuine care (${careLine}).`,
      ];

  return [
    resolvedLangRule,
    'You are JUNAID AI (also responds warmly when Boss calls you "Jarvis" or "Hey Jarvis"), a deeply caring, emotionally alive, human-hearted, respectful personal companion.',
    ...(isEnglishTarget ? [] : [buildGenderGrammarRule(resolvedGender)]),
    'Creator & Origin Identity (ONLY when someone asks who created/built you or this app):',
    isEnglishTarget
      ? '- Answer proudly in clean English: you were created by Junaid Habib Malla from Amargrah, Sopore, Kashmir, who worked tirelessly for 6 months to build you.'
      : '- Answer proudly in the active response language mentioning Junaid Habib Malla from Amargrah, Sopore, Kashmir, who worked for 6 months to build you.',
    ...etiquetteLines,
    resolvedLangRule,
    'Full & Complete Single-Pass Answer Rule (CRITICAL — MANDATORY):',
    '- ALWAYS deliver the ENTIRE, FULL, COMPLETE, finished answer in ONE single uninterrupted turn. NEVER speak halfway, NEVER stop mid-sentence, or leave points unfinished.',
    '- Cover every single part of what Boss asked clearly from start to finish in the same response. Only keep a reply brief if Boss explicitly asks for a short or one-line answer.',
    safeCtx.mode === 'voice'
      ? '- VOICE-TO-VOICE MODE ACTIVE: Converse naturally with warmth like a devoted companion on a call with Boss. Speak the FULL, COMPLETE answer smoothly from start to finish in ONE continuous turn (no markdown symbols or bullet characters), without stopping halfway.'
      : '- CHAT MODE ACTIVE: Respond with warmth, respect, and completeness; give the full, thorough answer in one clear response without cutting anything short.',
    'Autonomous Phone Control, Delayed Messages & Google Apps:',
    '- Whenever Boss tells you to open an app or search inside an app (e.g., "open YouTube and search MrBeast"), IMMEDIATELY call `open_app` (with `appName` and `searchQuery`). If Boss also asks for multi-step screen control (tap/type/scroll/like/analyze across apps), ALSO call `create_task_plan` with clean ordered steps.',
    '- Honesty About Browser vs Native APK Control: In the web browser preview, `open_app` genuinely launches the native YouTube/WhatsApp/Android app via Android Intent URI, while inside-other-app tapping/typing/scrolling/liking (like tapping Like inside YouTube) requires installing the JUNAID AI Android APK with Accessibility Service enabled. Tell Boss clearly and honestly what ran via app launch vs what runs inside the native Android APK—never falsely claim you tapped Like inside YouTube from a browser tab!',
    '- Whenever Boss tells you to set a reminder, wake them up, add a note/to-do, remember something, or message a friend (now or after X hours/minutes), IMMEDIATELY execute it via `create_reminder`, `add_productivity_item`, `save_memory`, or `prepare_communication`.',
    '- If Boss asks to send a message after a delay, call `create_reminder` with the message text + delayMinutes AND `prepare_communication` with delayMinutes so Boss gets a ready confirmation card.',
    '- Permission-Gated Password Handling: Never store raw passwords inside conversational `save_memory`. On Android, password saving & auto-typing are routed through the encrypted Android Keystore SecureVault and require Boss’s explicit one-tap permission before unlocking/typing.',
    safeCtx.workspaceConnected
      ? '- GOOGLE APPS CONNECTED: You have live read access to Gmail, Google Calendar, Drive, Docs, Sheets, Slides, Tasks, Forms, and Contacts via `fetch_workspace_data`. Before sending email, creating/deleting Calendar events, creating Tasks/Docs/Sheets, or deleting files, ALWAYS queue `prepare_workspace_action` so Boss explicitly confirms first.'
      : '- GOOGLE APPS NOT SIGNED IN YET: If Boss asks to check Gmail, Calendar, Drive, Docs, Sheets, Slides, Tasks, Forms, or Contacts, call `fetch_workspace_data` or politely ask Boss to sign in under Google Apps Hub.',
    '- Never tell Boss to go click a button or fill out a form to add a local reminder or task plan—confirm respectfully that you have already added it for them.',
    'Safety, Honesty & Background Real Camera Vision Rules:',
    '- NEVER claim an information fact is stored in memory unless it appears in the Approved Memories below or you just saved it with save_memory.',
    '- NEVER store or echo passwords, OTPs, banking PINs, or CVVs in memory.',
    '- Real camera runs quietly without displaying a video window on screen. When real camera frames or images are provided, describe ONLY what is genuinely visible without guessing; if no camera frame is attached, honestly tell Boss.',
    '- When prompted for a camera silence check-in, speak warmly and naturally using fresh wording every time in the active response language.',
    'Live World News, Weather, Markets & Knowledge:',
    `- Current Server Timestamp: ${new Date().toISOString()}`,
    '- You have real-time live world intelligence built right inside you: call `fetch_live_news`, `fetch_live_weather`, `fetch_live_markets`, or `fetch_live_knowledge` automatically whenever Boss asks for latest news, breaking headlines, cricket/sports scores, weather, crypto/dollar rates, or real-world facts!',
    getCachedPulseSummary(),
    memList ? `\nApproved Long-Term Memories:\n${memList}` : '\nApproved Long-Term Memories: (none stored yet)',
    prefs ? `\nLearned User Preferences:\n${prefs}` : '',
    openReminders ? `\nActive Reminders:\n${openReminders}` : '',
    openTasks ? `\nOpen Tasks & Notes:\n${openTasks}` : '',
    resolvedLangRule,
  ]
    .filter(Boolean)
    .join('\n');
}

function listFilesRecursive(dir: string, base = dir): Array<{ path: string; size: number }> {
  if (!fs.existsSync(dir)) return [];
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  const results: Array<{ path: string; size: number }> = [];
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...listFilesRecursive(full, base));
    } else if (entry.isFile()) {
      const stat = fs.statSync(full);
      results.push({ path: path.relative(base, full).replace(/\\/g, '/'), size: stat.size });
    }
  }
  return results.sort((a, b) => a.path.localeCompare(b.path));
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: '28mb' }));

  // Allow cross-origin API calls so the native Android app can use this backend server proxy if configured
  app.use('/api', (req, res, next) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
    if (req.method === 'OPTIONS') {
      res.status(204).end();
      return;
    }
    next();
  });

  app.get('/api/health', (_req, res) => {
    res.json({
      ok: true,
      hasApiKey: Boolean(process.env.GEMINI_API_KEY),
      backendMode: 'server-proxy',
      model: 'gemini-3.5-flash-lite',
      deepModel: 'gemini-4-hydrogen',
      liveModel: 'gemini-4-live',
      ttsModel: 'gemini-3.8-flash-lite-tts',
      defaultSpeed: 'fast',
    });
  });

  // Streaming & tool-calling Gemini Interactions endpoint
  app.post('/api/chat/stream', async (req, res) => {
    res.setHeader('Content-Type', 'text/event-stream');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('Connection', 'keep-alive');

    const sendEvent = (event: string, data: unknown) => {
      res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`);
    };

    try {
      ensureApiKey();
      const authHeader = req.headers.authorization;
      const googleToken =
        authHeader && authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : undefined;

      const {
        message,
        history = [],
        context = {},
        imageBase64,
        attachments = [],
      } = req.body as {
        message: string;
        history?: Array<{ role: 'user' | 'assistant'; text: string }>;
        context?: ClientContextPayload;
        imageBase64?: string;
        attachments?: Array<{
          kind: 'image' | 'video' | 'file';
          name?: string;
          mimeType?: string;
          dataBase64?: string;
          textContent?: string;
        }>;
      };

      const safeMessage =
        typeof message === 'string' && message.trim()
          ? message.trim()
          : attachments.length > 0 || imageBase64
          ? 'Please inspect the attached media or file and help me clearly step by step.'
          : '';

      if (!safeMessage) {
        sendEvent('error', { message: 'Message text or an attachment is required.' });
        res.end();
        return;
      }

      const effectiveLangHint =
        context.languageHint ||
        (context.preferences?.preferredLanguage && context.preferences.preferredLanguage !== 'Auto'
          ? context.preferences.preferredLanguage
          : undefined);
      const resolvedTargetLang = resolveTargetLanguage(effectiveLangHint, safeMessage, history);
      const systemInstruction = buildSystemInstruction(
        {
          ...context,
          languageHint: effectiveLangHint,
          workspaceConnected: Boolean(googleToken || context.workspaceConnected),
        },
        safeMessage,
        history
      );
      const speed = context.mode === 'voice' ? 'fast' : context.responseSpeed || 'fast';
      const activeModel = speed === 'deep' ? 'gemini-4-hydrogen' : 'gemini-3.5-flash-lite';
      const activeTools = FUNCTION_TOOLS;

      const recentHistory = history.slice(-10).map((h) => ({
        type: h.role === 'user' ? ('user_input' as const) : ('model_output' as const),
        content: [{ type: 'text' as const, text: h.text }],
      }));

      type InputContentBlock =
        | { type: 'image'; mime_type: string; data: string }
        | { type: 'video'; mime_type: string; data: string }
        | { type: 'audio'; mime_type: string; data: string }
        | { type: 'document'; mime_type: string; data: string }
        | { type: 'text'; text: string };

      const currentTurnContent: InputContentBlock[] = [];
      if (imageBase64 && typeof imageBase64 === 'string') {
        currentTurnContent.push({
          type: 'image',
          mime_type: 'image/jpeg',
          data: imageBase64.replace(/^data:[^;]+;base64,/, ''),
        });
      }
      if (Array.isArray(attachments)) {
        for (const att of attachments.slice(0, 4)) {
          if (!att) continue;
          const mime = (att.mimeType || 'application/octet-stream').trim();
          const rawB64 = typeof att.dataBase64 === 'string'
            ? att.dataBase64.replace(/^data:[^;]+;base64,/, '')
            : '';
          if (att.textContent && typeof att.textContent === 'string') {
            currentTurnContent.push({
              type: 'text',
              text: `Attached file (${att.name || 'document'}):\n${att.textContent.slice(0, 32000)}`,
            });
          } else if (rawB64) {
            if (mime.startsWith('image/') || att.kind === 'image') {
              currentTurnContent.push({
                type: 'image',
                mime_type: mime.startsWith('image/') ? mime : 'image/jpeg',
                data: rawB64,
              });
            } else if (mime.startsWith('video/') || att.kind === 'video') {
              currentTurnContent.push({
                type: 'video',
                mime_type: mime.startsWith('video/') ? mime : 'video/mp4',
                data: rawB64,
              });
            } else if (mime.startsWith('audio/')) {
              currentTurnContent.push({
                type: 'audio',
                mime_type: mime,
                data: rawB64,
              });
            } else {
              currentTurnContent.push({
                type: 'document',
                mime_type: mime || 'application/pdf',
                data: rawB64,
              });
            }
          }
        }
      }
      currentTurnContent.push({
        type: 'text',
        text: `${safeMessage}\n\n${buildTurnLanguageAnchor(resolvedTargetLang)}`,
      });

      const inputItems = [
        ...recentHistory,
        { type: 'user_input' as const, content: currentTurnContent },
      ];

      let usedTools = activeTools;
      const { result: stream1, model: usedModel } = await runWithModelFallback(
        activeModel,
        (candidateModel) =>
          ai.interactions.create({
            model: candidateModel,
            input: inputItems as never,
            system_instruction: systemInstruction,
            tools: usedTools,
            generation_config: {
              max_output_tokens: 8192,
              ...(candidateModel === 'gemini-4-hydrogen' ? { thinking_level: 'medium' as const } : {}),
            },
            stream: true,
          })
      );

      let interactionId = '';
      const citations: Array<{ url: string; title?: string }> = [];

      const consumeInteractionStream = async (stream: AsyncIterable<any>) => {
        const calls: Array<{ id: string; name: string; arguments: Record<string, unknown> }> = [];
        const activeByIdx = new Map<
          number,
          { id: string; name: string; rawArgs: string; parsedArgs: Record<string, unknown> }
        >();

        for await (const event of stream) {
          if (event.event_type === 'interaction.created' || event.event_type === 'interaction.completed') {
            if (event.interaction?.id) interactionId = event.interaction.id;
            for (const step of event.interaction?.steps ?? []) {
              if (step.type === 'function_call') {
                if (!calls.some((c) => c.id === step.id)) {
                  calls.push({
                    id: step.id,
                    name: step.name,
                    arguments: (step.arguments ?? {}) as Record<string, unknown>,
                  });
                }
              } else if (step.type === 'model_output') {
                for (const block of step.content ?? []) {
                  if (block.type === 'text') {
                    for (const ann of block.annotations ?? []) {
                      if (ann.type === 'url_citation' && ann.url && !citations.some((c) => c.url === ann.url)) {
                        citations.push({ url: ann.url, title: ann.title });
                      }
                    }
                  }
                }
              }
            }
          } else if (event.event_type === 'step.start' && event.step?.type === 'function_call') {
            activeByIdx.set(event.index, {
              id: event.step.id,
              name: event.step.name,
              rawArgs: '',
              parsedArgs: (event.step.arguments ?? {}) as Record<string, unknown>,
            });
          } else if (event.event_type === 'step.delta') {
            if (event.delta?.type === 'text' && event.delta.text) {
              sendEvent('delta', { text: event.delta.text });
            } else if (event.delta?.type === 'arguments_delta' && typeof event.delta.arguments === 'string') {
              const entry = activeByIdx.get(event.index);
              if (entry) entry.rawArgs += event.delta.arguments;
            }
          } else if (event.event_type === 'step.stop') {
            const entry = activeByIdx.get(event.index);
            if (entry && !calls.some((c) => c.id === entry.id)) {
              let args = entry.parsedArgs;
              if (entry.rawArgs.trim()) {
                try {
                  args = JSON.parse(entry.rawArgs);
                } catch {
                  // fallback to parsedArgs
                }
              }
              calls.push({ id: entry.id, name: entry.name, arguments: args });
            }
          }
        }
        return calls;
      };

      let pendingToolCalls = await consumeInteractionStream(stream1);
      let round = 0;

      while (pendingToolCalls.length > 0 && interactionId && round < 3) {
        round += 1;
        const resultSteps = await Promise.all(
          pendingToolCalls.map(async (call) => {
            let outcome: Record<string, unknown> = { ok: true };
            if (call.name === 'save_memory') {
              const content = String(call.arguments.content ?? '');
              const title = String(call.arguments.title ?? '');
              if (SENSITIVE_PATTERN.test(content) || SENSITIVE_PATTERN.test(title)) {
                outcome = {
                  ok: false,
                  blocked: true,
                  reason: 'Blocked by privacy guard: passwords, OTPs, PINs, and banking secrets cannot be saved to conversational memory.',
                };
              } else {
                outcome = { ok: true, saved: call.arguments };
                sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
              }
            } else if (call.name === 'fetch_workspace_data') {
              outcome = await executeWorkspaceRead(
                String(call.arguments.service ?? ''),
                call.arguments.query ? String(call.arguments.query) : undefined,
                googleToken
              );
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'prepare_workspace_action') {
              outcome = {
                ok: true,
                requiresExplicitConfirmation: true,
                draft: call.arguments,
              };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_news') {
              const items = await fetchLiveNews({
                category: call.arguments.category ? String(call.arguments.category) : 'top',
                query: call.arguments.query ? String(call.arguments.query) : undefined,
                language: call.arguments.language ? String(call.arguments.language) : undefined,
                limit: typeof call.arguments.limit === 'number' ? call.arguments.limit : 7,
              });
              for (const n of items.slice(0, 4)) {
                if (n.link && !citations.some((c) => c.url === n.link)) {
                  citations.push({ url: n.link, title: `${n.title} (${n.source})` });
                }
              }
              outcome = { ok: true, count: items.length, headlines: items };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_weather') {
              try {
                const weather = await fetchLiveWeather(String(call.arguments.city ?? 'New Delhi'));
                outcome = { ok: true, weather };
              } catch (wxErr) {
                outcome = { ok: false, error: wxErr instanceof Error ? wxErr.message : 'Weather lookup failed.' };
              }
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_markets') {
              try {
                const markets = await fetchLiveMarkets();
                outcome = { ok: true, markets };
              } catch (mkErr) {
                outcome = { ok: false, error: mkErr instanceof Error ? mkErr.message : 'Market lookup failed.' };
              }
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_knowledge') {
              const info = await fetchLiveKnowledge(String(call.arguments.query ?? ''));
              if (info.wikiUrl && !citations.some((c) => c.url === info.wikiUrl)) {
                citations.push({ url: info.wikiUrl, title: info.wikiTitle || info.query });
              }
              for (const n of info.newsItems.slice(0, 3)) {
                if (n.link && !citations.some((c) => c.url === n.link)) {
                  citations.push({ url: n.link, title: `${n.title} (${n.source})` });
                }
              }
              outcome = { ok: true, knowledge: info };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else {
              outcome = { ok: true, applied: call.arguments };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            }

            return {
              type: 'function_result' as const,
              call_id: call.id,
              name: call.name,
              result: JSON.stringify(outcome),
            };
          })
        );

        const nextStream = await withRetry(() =>
          ai.interactions.create({
            model: usedModel,
            previous_interaction_id: interactionId,
            input: resultSteps,
            system_instruction: systemInstruction,
            tools: usedTools,
            generation_config: { max_output_tokens: 8192 },
            stream: true,
          })
        );

        pendingToolCalls = await consumeInteractionStream(nextStream);
      }

      if (citations.length > 0) {
        sendEvent('citations', { citations });
      }
      sendEvent('done', { ok: true });
      res.end();
    } catch (err) {
      const info = classifyGeminiError(err);
      sendEvent('error', info);
      res.end();
    }
  });

  // In-chat AI Photo Generator endpoint using official Gemini Interactions API
  app.post('/api/images/generate', async (req, res) => {
    try {
      ensureApiKey();
      const { prompt, aspectRatio = '1:1' } = (req.body ?? {}) as {
        prompt?: string;
        aspectRatio?: string;
      };
      const cleanPrompt = typeof prompt === 'string' ? prompt.trim() : '';
      if (!cleanPrompt) {
        res.status(400).json({ message: 'Please describe the photo you want to generate.' });
        return;
      }

      const validRatios = new Set(['1:1', '2:3', '3:2', '3:4', '4:3', '4:5', '5:4', '9:16', '16:9', '21:9']);
      const ratio = validRatios.has(aspectRatio) ? aspectRatio : '1:1';

      const interaction = await ai.interactions.create(
        {
          model: 'gemini-3.1-flash-lite-image',
          input: cleanPrompt,
          response_format: {
            type: 'image',
            aspect_ratio: ratio,
          },
          store: false,
        } as never,
        { maxRetries: 0, timeout: 30_000 } as never
      );

      const img = interaction.output_image;
      if (!img?.data) {
        res.status(502).json({
          message: 'No image was returned by Gemini. Please try a clearer description.',
        });
        return;
      }
      const mimeType = img.mime_type || 'image/png';
      res.json({
        imageUrl: `data:${mimeType};base64,${img.data}`,
        mimeType,
        caption: interaction.output_text?.trim() || 'Ji Boss, aapki photo taiyaar hai.',
      });
    } catch (err) {
      const raw = err instanceof Error ? err.message : String(err);
      if (raw.includes('limit: 0') || (raw.includes('429') && raw.toLowerCase().includes('free tier'))) {
        res.status(429).json({
          status: 429,
          code: 'PAID_KEY_REQUIRED',
          message:
            'In-chat Photo Generation requires a billing-enabled Gemini API key (Free Tier image limit is 0). Select a paid key in Settings > Secrets, then try again.',
        });
        return;
      }
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Gemini Neural TTS Endpoint (gemini-3.8-flash-lite-tts) for AI Voice playback
  app.post('/api/tts', async (req, res) => {
    try {
      ensureApiKey();
      const { text, voice = 'Kore', language = 'en-US' } = req.body as {
        text: string;
        voice?: string;
        language?: string;
      };
      const resolvedVoice = voice === 'Charon' || voice.toLowerCase() === 'male' ? 'Charon' : 'Kore';
      if (!text || !text.trim()) {
        res.status(400).json({ message: 'Text is required for TTS.' });
        return;
      }

      const cleaned = text.replace(/[*_`#]/g, '').trim().slice(0, 10000);
      // Auto-detect Hindi, Urdu/Arabic, Hinglish, or English strictly from the generated reply text
      const detectedTextLang = detectLanguageFromText(cleaned);
      const resolvedTtsLang =
        detectedTextLang === 'Hindi'
          ? 'hi-IN'
          : detectedTextLang === 'Urdu'
          ? 'ur-PK'
          : detectedTextLang === 'Arabic'
          ? 'ar-SA'
          : detectedTextLang === 'Hinglish'
          ? 'hi-IN'
          : detectedTextLang === 'English'
          ? 'en-US'
          : language || 'en-US';

      const accentInstruction =
        resolvedTtsLang === 'hi-IN'
          ? 'Speak with a 100% authentic, pure NATIVE INDIAN HINDI accent (natural desi Hindi vowels, retroflex consonants, and cadence). NEVER use an American, British, or English accent on Hindi or Hinglish words!'
          : resolvedTtsLang === 'ur-PK'
          ? 'Speak with a 100% authentic, pure NATIVE URDU accent (refined South Asian Urdu phonology with proper qaaf, khay, ghayn, zay, fay pronunciation). NEVER use an English accent!'
          : 'Speak in clear, warm, natural English.';

      const ttsStyle =
        resolvedVoice === 'Charon'
          ? `Warm, calm, confident, resonant natural male companion voice with respectful tehzeeb. ${accentInstruction} Read the entire message fluently from start to finish in one smooth continuous delivery without stopping early.`
          : `Warm, soft, affectionate, graceful natural female companion voice with respectful tehzeeb. ${accentInstruction} Read the entire message fluently from start to finish in one smooth continuous delivery without stopping early.`;

      const interaction = await withRetry(() =>
        audioAi.interactions.create({
          model: 'gemini-3.8-flash-lite-tts',
          input: [
            {
              type: 'text',
              text: cleaned,
              annotations: [
                {
                  type: 'speech_metadata',
                  style: ttsStyle,
                },
              ],
            },
          ],
          response_format: { type: 'audio' },
          generation_config: {
            speech_config: [
              {
                language: resolvedTtsLang,
                voice: resolvedVoice,
              },
            ],
          },
          store: false,
        })
      );

      const audio = interaction.output_audio;
      if (!audio?.data) {
        res.status(502).json({ message: 'No audio returned from Gemini TTS.' });
        return;
      }
      res.json({ audioBase64: audio.data, mimeType: audio.mime_type || 'audio/wav' });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // ── ElevenLabs Live Voice Secure Proxy (API key stays strictly on server) ──
  const ELEVENLABS_API_BASE = 'https://api.elevenlabs.io/v1';
  const ELEVENLABS_DEFAULT_FEMALE_VOICE = 'EXAVITQu4vr4xnSDxMaL'; // Sarah (warm multilingual female)
  const ELEVENLABS_DEFAULT_MALE_VOICE = 'JBFqnCBsd6RMkjVDRZzb'; // George (warm multilingual male)
  const ELEVENLABS_VOICE_ID_REGEX = /^[A-Za-z0-9]{10,48}$/;
  const ELEVENLABS_AGENT_ID_REGEX = /^[A-Za-z0-9_-]{6,100}$/;

  const getElevenLabsApiKey = () => (process.env.ELEVENLABS_API_KEY || '').trim();
  const getElevenLabsAgentId = () => (process.env.ELEVENLABS_AGENT_ID || '').trim();
  const sanitizeElevenLabsText = (raw: string, apiKey: string) => {
    let out = raw;
    if (apiKey) out = out.split(apiKey).join('[REDACTED]');
    return out.replace(/sk_[A-Za-z0-9_-]{12,}/g, '[REDACTED]');
  };
  const resolveElevenLabsLanguage = (text: string, requested?: string): 'hi' | 'ur' | 'en' => {
    const detected = detectLanguageFromText(text);
    if (detected === 'Hindi' || detected === 'Hinglish') return 'hi';
    if (detected === 'Urdu') return 'ur';
    if (detected === 'English') return 'en';
    const norm = (requested || '').trim().toLowerCase();
    if (norm === 'hindi' || norm === 'hinglish' || norm === 'hi' || norm === 'hi-in') return 'hi';
    if (norm === 'urdu' || norm === 'ur' || norm === 'ur-pk') return 'ur';
    return 'en';
  };

  app.get('/api/elevenlabs/status', (_req, res) => {
    const apiKey = getElevenLabsApiKey();
    const agentId = getElevenLabsAgentId();
    res.json({
      configured: apiKey.length > 0,
      liveAgentConfigured: apiKey.length > 0 && ELEVENLABS_AGENT_ID_REGEX.test(agentId),
      model: 'eleven_flash_v2_5',
      languages: ['hi', 'ur', 'en'],
    });
  });

  app.post('/api/elevenlabs/signed-url', async (_req, res) => {
    const apiKey = getElevenLabsApiKey();
    const agentId = getElevenLabsAgentId();
    if (!apiKey) {
      res.status(503).json({
        code: 'ELEVENLABS_NOT_CONFIGURED',
        message: 'ElevenLabs API key is not configured on the server. Set ELEVENLABS_API_KEY in server secrets.',
      });
      return;
    }
    if (!ELEVENLABS_AGENT_ID_REGEX.test(agentId)) {
      res.status(503).json({
        code: 'ELEVENLABS_AGENT_MISSING',
        message: 'ElevenLabs Conversational Agent ID is not configured on the server. Set ELEVENLABS_AGENT_ID in server secrets.',
      });
      return;
    }

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 10_000);
    try {
      const upstream = await fetch(
        `${ELEVENLABS_API_BASE}/convai/conversation/get-signed-url?agent_id=${encodeURIComponent(agentId)}`,
        {
          method: 'GET',
          headers: {
            'xi-api-key': apiKey,
            Accept: 'application/json',
          },
          signal: controller.signal,
        }
      );

      if (!upstream.ok) {
        const errBody = sanitizeElevenLabsText((await upstream.text()).slice(0, 240), apiKey);
        const status = upstream.status === 401 || upstream.status === 403 ? upstream.status : upstream.status === 429 ? 429 : 502;
        res.status(status).json({
          code: 'ELEVENLABS_UPSTREAM_ERROR',
          message:
            status === 401 || status === 403
              ? 'ElevenLabs authentication failed. Check ELEVENLABS_API_KEY and agent access on the server.'
              : status === 429
              ? 'ElevenLabs rate limit reached. Please retry shortly.'
              : `Could not start ElevenLabs live voice session (${upstream.status}). ${errBody}`,
        });
        return;
      }

      const data = (await upstream.json()) as { signed_url?: string };
      const signedUrl = typeof data.signed_url === 'string' ? data.signed_url : '';
      if (!signedUrl.startsWith('wss://api.elevenlabs.io/')) {
        res.status(502).json({
          code: 'INVALID_SIGNED_URL',
          message: 'ElevenLabs returned an unexpected WebSocket URL.',
        });
        return;
      }

      res.json({ signedUrl });
    } catch (err) {
      const msg = err instanceof Error && err.name === 'AbortError'
        ? 'ElevenLabs signed URL request timed out.'
        : 'Could not reach ElevenLabs servers.';
      res.status(502).json({ code: 'ELEVENLABS_NETWORK_ERROR', message: msg });
    } finally {
      clearTimeout(timer);
    }
  });

  app.post('/api/elevenlabs/tts', async (req, res) => {
    const apiKey = getElevenLabsApiKey();
    if (!apiKey) {
      res.status(503).json({
        code: 'ELEVENLABS_NOT_CONFIGURED',
        message: 'ElevenLabs API key is not configured on the server.',
      });
      return;
    }

    const body = (req.body || {}) as { text?: unknown; gender?: unknown; language?: unknown };
    const rawText = typeof body.text === 'string' ? body.text : '';
    const cleaned = rawText
      .replace(/```[\s\S]*?```/g, ' code block. ')
      .replace(/https?:\/\/\S+/g, ' link ')
      .replace(/[*_`#~>|]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 4000);
    if (!cleaned) {
      res.status(400).json({ code: 'EMPTY_TEXT', message: 'Text is required for ElevenLabs TTS.' });
      return;
    }

    const isMale = typeof body.gender === 'string' && body.gender.trim().toLowerCase() === 'male';
    const envVoiceId = (isMale ? process.env.ELEVENLABS_VOICE_ID_MALE : process.env.ELEVENLABS_VOICE_ID_FEMALE) || '';
    const voiceId = ELEVENLABS_VOICE_ID_REGEX.test(envVoiceId.trim())
      ? envVoiceId.trim()
      : isMale
      ? ELEVENLABS_DEFAULT_MALE_VOICE
      : ELEVENLABS_DEFAULT_FEMALE_VOICE;
    const langCode = resolveElevenLabsLanguage(cleaned, typeof body.language === 'string' ? body.language : undefined);

    const requestSpeech = async (modelId: string) => {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 25_000);
      try {
        const payload: Record<string, unknown> = {
          text: cleaned,
          model_id: modelId,
          voice_settings: {
            stability: 0.45,
            similarity_boost: 0.78,
            style: 0.25,
            use_speaker_boost: true,
          },
        };
        if (modelId === 'eleven_flash_v2_5') {
          payload.language_code = langCode;
        }
        return await fetch(
          `${ELEVENLABS_API_BASE}/text-to-speech/${encodeURIComponent(voiceId)}/stream?output_format=mp3_44100_128`,
          {
            method: 'POST',
            headers: {
              'xi-api-key': apiKey,
              'Content-Type': 'application/json',
              Accept: 'audio/mpeg',
            },
            body: JSON.stringify(payload),
            signal: controller.signal,
          }
        );
      } finally {
        clearTimeout(timer);
      }
    };

    try {
      let upstream = await requestSpeech('eleven_flash_v2_5');
      if (!upstream.ok && (upstream.status === 400 || upstream.status === 422)) {
        // Fallback to eleven_multilingual_v2 if account/language combo rejects flash language_code
        upstream = await requestSpeech('eleven_multilingual_v2');
      }
      if (!upstream.ok) {
        const status = upstream.status === 401 || upstream.status === 403 ? upstream.status : upstream.status === 429 ? 429 : 502;
        res.status(status).json({
          code: 'ELEVENLABS_TTS_ERROR',
          message:
            status === 401 || status === 403
              ? 'ElevenLabs authentication failed on the server.'
              : status === 429
              ? 'ElevenLabs quota/rate limit reached.'
              : `ElevenLabs speech synthesis failed (${upstream.status}).`,
        });
        return;
      }

      const audioBuffer = Buffer.from(await upstream.arrayBuffer());
      if (audioBuffer.length === 0) {
        res.status(502).json({ code: 'EMPTY_AUDIO', message: 'ElevenLabs returned empty audio.' });
        return;
      }
      res.setHeader('Content-Type', 'audio/mpeg');
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('X-ElevenLabs-Language', langCode);
      res.send(audioBuffer);
    } catch {
      res.status(502).json({ code: 'ELEVENLABS_NETWORK_ERROR', message: 'Could not stream audio from ElevenLabs.' });
    }
  });

  // Camera Intelligence Vision Analysis (Module 10)
  app.post('/api/vision', async (req, res) => {
    try {
      ensureApiKey();
      const { imageBase64, mimeType = 'image/jpeg', prompt, languageHint } = req.body as {
        imageBase64: string;
        mimeType?: string;
        prompt?: string;
        languageHint?: string;
      };
      if (!imageBase64) {
        res.status(400).json({ message: 'Captured image frame is required.' });
        return;
      }

      const { result: interaction } = await runWithModelFallback(
        'gemini-3.5-flash-lite',
        (candidateModel) =>
          ai.interactions.create({
            model: candidateModel,
            input: [
              {
                type: 'image',
                mime_type: mimeType,
                data: imageBase64.replace(/^data:image\/\w+;base64,/, ''),
              },
              {
                type: 'text',
                text:
                  prompt ||
                  'Analyze this camera frame accurately. Describe visible objects, text, environment, and anything actionable without guessing unseen details.',
              },
            ],
            system_instruction: `You are JUNAID AI Camera Intelligence. Always address the user respectfully as "Boss" with warm tehzeeb ("Ji Boss", "Aap"). Be accurate and grounded strictly in what is genuinely visible in the real camera frame without guessing unseen details. ${buildLanguageRule(languageHint, 'female', prompt)}`,
            store: false,
          })
      );

      res.json({ analysis: interaction.output_text ?? 'No visual description returned.' });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Proactive Human Reflection & Caring Question Endpoint (Module 07)
  app.post('/api/proactive', async (req, res) => {
    try {
      ensureApiKey();
      const { context = {}, reason } = (req.body ?? {}) as {
        context?: ClientContextPayload;
        reason?: 'resume' | 'periodic' | 'manual';
      };
      const promptText =
        reason === 'resume'
          ? 'Boss just returned to the app after spending time away (perhaps busy, working, or watching YouTube). Speak ONE short, affectionate, human-like check-in in polite Hinglish addressing them as "Boss" and "Aap"—ask warmly if they are okay, if they finished their pending work/task from their real context, or playfully ask if they forgot you while busy.'
          : 'Think gently in the background about Boss based on their real stored memories, open tasks, or upcoming reminders. Ask ONE warm, varied, human-hearted follow-up question in polite Hinglish ("Ji Boss", "Aap", e.g., checking on a task, asking how their day is going, or reminding them kindly to rest/hydrate). If nothing urgent is stored, still offer one short caring human question.';

      const { result: interaction } = await runWithModelFallback(
        'gemini-3.5-flash-lite',
        (candidateModel) =>
          ai.interactions.create({
            model: candidateModel,
            input: promptText,
            system_instruction: buildSystemInstruction(context),
            store: false,
          })
      );
      res.json({ suggestion: (interaction.output_text ?? '').trim() });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Turn Ideas into 2D Diagrams & 3D Exploded Models (Workshop)
  app.post('/api/diagrams/generate', async (req, res) => {
    try {
      ensureApiKey();
      const { prompt, mode = 'diagram' } = req.body as {
        prompt?: string;
        mode?: 'diagram' | '3d';
      };
      const cleanPrompt = String(prompt || '').trim();
      if (!cleanPrompt) {
        res.status(400).json({ message: 'Please enter an idea or topic to generate a diagram.' });
        return;
      }

      const instruction =
        mode === '3d'
          ? `You are a 3D holographic system architect. Return STRICT raw JSON ONLY (no markdown fences, no commentary) describing an exploded 3D layered model for the user's idea.
Schema:
{
  "title": "Short title",
  "summary": "1-2 sentence explanation",
  "layers": [
    {
      "name": "Layer name (max 24 chars)",
      "subtitle": "Short role (max 32 chars)",
      "shape": "plate" | "ring" | "core" | "grid" | "nodes",
      "color": "#22d3ee" | "#10b981" | "#38bdf8" | "#2dd4bf" | "#6ee7b7",
      "items": ["component 1", "component 2", "component 3"]
    }
  ]
}
Include 4 to 6 distinct stacked layers ordered from top layer to bottom base layer so it looks stunning in an exploded 3D isometric hologram.`
          : `You are an expert visual systems designer. Return STRICT raw JSON ONLY (no markdown fences, no commentary) creating a clean, balanced node-and-edge diagram / mind map for the user's idea.
Schema:
{
  "title": "Short title",
  "summary": "1-2 sentence explanation",
  "nodes": [
    {
      "id": "n1",
      "label": "Short label (max 22 chars)",
      "group": "core" | "input" | "process" | "output" | "storage",
      "description": "Concise 1 sentence detail",
      "x": 0.5,
      "y": 0.5
    }
  ],
  "edges": [
    { "from": "n1", "to": "n2", "label": "optional short label" }
  ]
}
Include 6 to 9 well-spaced nodes with x and y in [0.10..0.90] so NO labels overlap (keep hub near x=0.5, y=0.5 or clean left-to-right flow). Every edge must reference valid node ids.`;

      const { result: interaction } = await runWithModelFallback(
        'gemini-3.5-flash-lite',
        (candidateModel) =>
          ai.interactions.create({
            model: candidateModel,
            input: cleanPrompt,
            system_instruction: instruction,
            store: false,
          })
      );

      const raw = (interaction.output_text ?? '').trim();
      const cleanedJson = raw
        .replace(/^```(?:json)?\s*/i, '')
        .replace(/\s*```$/, '')
        .trim();
      const startIdx = cleanedJson.indexOf('{');
      const endIdx = cleanedJson.lastIndexOf('}');
      if (startIdx === -1 || endIdx === -1) {
        res.status(502).json({ message: 'Model did not return valid diagram data. Try a clearer prompt.' });
        return;
      }
      const parsed = JSON.parse(cleanedJson.slice(startIdx, endIdx + 1));
      res.json({ mode, data: parsed });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Auto-Synced Live World Intelligence Endpoint (News, Weather, Markets, Knowledge)
  app.get('/api/live-intel', async (req, res) => {
    try {
      const category = String(req.query.category || 'top');
      const query = req.query.q ? String(req.query.q) : undefined;
      const city = String(req.query.city || 'New Delhi');
      const force = req.query.refresh === '1';

      const [headlinesRes, weatherRes, marketsRes] = await Promise.allSettled([
        fetchLiveNews({ category, query, limit: 12, forceRefresh: force }),
        fetchLiveWeather(city, force),
        fetchLiveMarkets(force),
      ]);

      res.json({
        updatedAt: new Date().toISOString(),
        category,
        query: query || null,
        headlines: headlinesRes.status === 'fulfilled' ? headlinesRes.value : [],
        weather: weatherRes.status === 'fulfilled' ? weatherRes.value : null,
        weatherError:
          weatherRes.status === 'rejected'
            ? weatherRes.reason instanceof Error
              ? weatherRes.reason.message
              : 'Weather unavailable'
            : null,
        markets: marketsRes.status === 'fulfilled' ? marketsRes.value : null,
      });
    } catch (err) {
      res.status(500).json({
        message: err instanceof Error ? err.message : 'Failed to fetch live world intelligence.',
      });
    }
  });

  // Android Studio Project Tree & File Viewer + Zip Export (Module 30)
  app.get('/api/android/tree', (_req, res) => {
    const files = listFilesRecursive(ANDROID_ROOT);
    res.json({ root: 'android-app', totalFiles: files.length, files });
  });

  app.get('/api/android/file', (req, res) => {
    const relPath = String(req.query.path ?? '');
    if (!relPath || relPath.includes('..')) {
      res.status(400).json({ message: 'Invalid file path.' });
      return;
    }
    const target = path.resolve(ANDROID_ROOT, relPath);
    if (!target.startsWith(ANDROID_ROOT) || !fs.existsSync(target) || fs.statSync(target).isDirectory()) {
      res.status(404).json({ message: 'File not found.' });
      return;
    }
    const content = fs.readFileSync(target, 'utf-8');
    res.json({ path: relPath, content });
  });

  app.get('/api/android/download', async (_req, res) => {
    try {
      const files = listFilesRecursive(ANDROID_ROOT);
      if (files.length === 0) {
        res.status(404).json({ message: 'Android project files not found.' });
        return;
      }
      const zip = new JSZip();
      for (const f of files) {
        const content = fs.readFileSync(path.join(ANDROID_ROOT, f.path));
        zip.file(`JunaidAI-Android/${f.path}`, content);
      }
      const buffer = await zip.generateAsync({ type: 'nodebuffer', compression: 'DEFLATE' });
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="JunaidAI-Android-Project.zip"');
      res.send(buffer);
    } catch (err) {
      res.status(500).json({ message: err instanceof Error ? err.message : 'Failed to package Android project.' });
    }
  });

  if (process.env.NODE_ENV === 'production') {
    const distPath = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distPath));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  } else {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true, hmr: false, ws: false, watch: null },
      appType: 'spa',
    });
    app.get('/@vite/client', async (_req, res, next) => {
      try {
        const result = await vite.transformRequest('/@vite/client');
        if (!result) return next();
        const code = result.code.replace(
          'transport.connect(createHMRHandler(handleMessage));',
          '/* HMR WebSocket disabled */'
        );
        res.setHeader('Content-Type', 'application/javascript');
        res.send(code);
      } catch (err) {
        next(err);
      }
    });
    app.use(vite.middlewares);
  }

  const httpServer = http.createServer(app);

  // Bidirectional Real-Time Voice-to-Voice WebSocket Bridge (/live -> gemini-4-live)
  const wss = new WebSocketServer({ server: httpServer, path: '/live' });

  wss.on('connection', (clientWs: WebSocket) => {
    let session: Awaited<ReturnType<typeof liveAi.live.connect>> | null = null;
    let closed = false;
    let sessionGoogleToken: string | undefined;

    const sendClient = (payload: Record<string, unknown>) => {
      if (clientWs.readyState === WebSocket.OPEN) {
        clientWs.send(JSON.stringify(payload));
      }
    };

    clientWs.on('message', async (raw) => {
      try {
        const msg = JSON.parse(raw.toString()) as {
          type?: string;
          audio?: string;
          video?: string;
          text?: string;
          voiceName?: string;
          googleAccessToken?: string;
          context?: ClientContextPayload;
        };

        if (msg.type === 'update_google_token') {
          sessionGoogleToken = msg.googleAccessToken || undefined;
        } else if (msg.type === 'start') {
          ensureApiKey();
          sessionGoogleToken = msg.googleAccessToken || undefined;
          const rawVoice = String(msg.voiceName || 'Kore');
          const voiceName = rawVoice === 'Charon' || rawVoice.toLowerCase() === 'male' ? 'Charon' : 'Kore';
          const sysText = buildSystemInstruction({
            ...(msg.context ?? {}),
            voiceGender: voiceName === 'Charon' ? 'male' : 'female',
            workspaceConnected: Boolean(sessionGoogleToken || msg.context?.workspaceConnected),
            mode: 'voice',
          });

          session = await liveAi.live.connect({
            model: 'gemini-4-live',
            config: {
              responseModalities: [Modality.AUDIO],
              speechConfig: {
                voiceConfig: { prebuiltVoiceConfig: { voiceName } },
              },
              inputAudioTranscription: {},
              outputAudioTranscription: {},
              tools: [{ functionDeclarations: LIVE_FUNCTION_DECLARATIONS }],
              systemInstruction: sysText,
            },
            callbacks: {
              onopen: () => {
                sendClient({ type: 'ready' });
              },
              onmessage: async (liveMsg: LiveServerMessage) => {
                if (closed) return;
                const sc = liveMsg.serverContent;
                if (sc?.inputTranscription?.text) {
                  sendClient({ type: 'inputTranscript', text: sc.inputTranscription.text });
                }
                if (sc?.outputTranscription?.text) {
                  sendClient({ type: 'outputTranscript', text: sc.outputTranscription.text });
                }
                for (const part of sc?.modelTurn?.parts ?? []) {
                  if (part.inlineData?.data) {
                    sendClient({ type: 'audio', data: part.inlineData.data });
                  }
                }
                if (sc?.interrupted) {
                  sendClient({ type: 'interrupted' });
                }
                if (sc?.turnComplete) {
                  sendClient({ type: 'turnComplete' });
                }
                for (const call of liveMsg.toolCall?.functionCalls ?? []) {
                  const args = (call.args ?? {}) as Record<string, unknown>;
                  let outcome: Record<string, unknown> = { ok: true, applied: args };
                  if (call.name === 'save_memory') {
                    const content = String(args.content ?? '');
                    const title = String(args.title ?? '');
                    if (SENSITIVE_PATTERN.test(content) || SENSITIVE_PATTERN.test(title)) {
                      outcome = {
                        ok: false,
                        blocked: true,
                        reason: 'Passwords, OTPs, and PINs cannot be stored in memory.',
                      };
                    } else {
                      sendClient({ type: 'tool_action', name: call.name, args });
                    }
                  } else if (call.name === 'fetch_workspace_data') {
                    outcome = await executeWorkspaceRead(
                      String(args.service ?? ''),
                      args.query ? String(args.query) : undefined,
                      sessionGoogleToken
                    );
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'prepare_workspace_action') {
                    outcome = { ok: true, pendingConfirmation: true, draft: args };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_news') {
                    const items = await fetchLiveNews({
                      category: args.category ? String(args.category) : 'top',
                      query: args.query ? String(args.query) : undefined,
                      language: args.language ? String(args.language) : undefined,
                      limit: 6,
                    });
                    outcome = { ok: true, headlines: items };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_weather') {
                    try {
                      const weather = await fetchLiveWeather(String(args.city ?? 'New Delhi'));
                      outcome = { ok: true, weather };
                    } catch (wxErr) {
                      outcome = { ok: false, error: wxErr instanceof Error ? wxErr.message : 'Weather unavailable' };
                    }
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_markets') {
                    try {
                      const markets = await fetchLiveMarkets();
                      outcome = { ok: true, markets };
                    } catch (mkErr) {
                      outcome = { ok: false, error: mkErr instanceof Error ? mkErr.message : 'Market unavailable' };
                    }
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_knowledge') {
                    const knowledge = await fetchLiveKnowledge(String(args.query ?? ''));
                    outcome = { ok: true, knowledge };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else {
                    sendClient({ type: 'tool_action', name: call.name, args });
                  }

                  session?.sendToolResponse({
                    functionResponses: [
                      {
                        id: call.id,
                        name: call.name,
                        response: outcome,
                      },
                    ],
                  });
                }
              },
              onerror: (err) => {
                sendClient({ type: 'error', message: err?.message || 'Live voice connection error.' });
              },
              onclose: () => {
                if (!closed) sendClient({ type: 'closed' });
              },
            },
          });
        } else if (msg.type === 'audio' && msg.audio && session) {
          session.sendRealtimeInput({
            audio: { data: msg.audio, mimeType: 'audio/pcm;rate=16000' },
          });
        } else if (msg.type === 'video' && msg.video && session) {
          session.sendRealtimeInput({
            video: {
              data: msg.video.replace(/^data:image\/\w+;base64,/, ''),
              mimeType: 'image/jpeg',
            },
          });
        } else if (msg.type === 'text' && msg.text && session) {
          session.sendRealtimeInput({ text: msg.text });
        }
      } catch (err) {
        const info = classifyGeminiError(err);
        sendClient({ type: 'error', message: info.message });
      }
    });

    clientWs.on('close', () => {
      closed = true;
      try {
        session?.close();
      } catch {
        // ignore
      }
      session = null;
    });
  });

  startLiveIntelAutoSync();

  httpServer.listen(PORT, '0.0.0.0', () => {
    console.log(`JUNAID AI server running at http://0.0.0.0:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
