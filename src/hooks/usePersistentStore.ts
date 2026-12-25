import { useEffect, useState } from 'react';
import type {
  AdaptivePreferences,
  ChatMessage,
  MemoryItem,
  ProductivityItem,
  ReminderItem,
  TaskPlan,
} from '../types';

const STORAGE_KEY = 'junaid_ai_state_v1';

export interface JunaidStoreState {
  memories: MemoryItem[];
  preferences: AdaptivePreferences;
  reminders: ReminderItem[];
  productivity: ProductivityItem[];
  plans: TaskPlan[];
  messages: ChatMessage[];
}

const DEFAULT_PREFS: AdaptivePreferences = {
  preferredLanguage: 'Auto',
  responseLength: 'detailed',
  responseSpeed: 'fast',
  communicationTone: 'natural',
  voiceSpeed: 1.05,
  voiceName: '',
  voiceGender: 'female',
  aiVoicePreset: 'Kore',
  quietHoursEnabled: true,
  quietStart: '23:00',
  quietEnd: '07:00',
  proactiveFrequency: 'balanced',
  backgroundVoiceEnabled: false,
};

const DEFAULT_STATE: JunaidStoreState = {
  memories: [
    {
      id: 'mem-device',
      category: 'device',
      title: 'Primary Android Target',
      content: 'Realme 5s running Android 10 (API 29, 4GB RAM).',
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
    },
  ],
  preferences: DEFAULT_PREFS,
  reminders: [],
  productivity: [],
  plans: [],
  messages: [],
};

function loadInitialState(): JunaidStoreState {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_STATE;
    const parsed = JSON.parse(raw) as Partial<JunaidStoreState>;
    return {
      memories: Array.isArray(parsed.memories) ? parsed.memories : DEFAULT_STATE.memories,
      preferences: (() => {
        const merged = { ...DEFAULT_PREFS, ...(parsed.preferences ?? {}) };
        const isMale = merged.voiceGender === 'male' || merged.aiVoicePreset === 'Charon';
        return {
          ...merged,
          voiceGender: isMale ? 'male' : 'female',
          aiVoicePreset: isMale ? 'Charon' : 'Kore',
        };
      })(),
      reminders: Array.isArray(parsed.reminders) ? parsed.reminders : [],
      productivity: Array.isArray(parsed.productivity) ? parsed.productivity : [],
      plans: Array.isArray(parsed.plans) ? parsed.plans : [],
      messages: Array.isArray(parsed.messages) ? parsed.messages : [],
    };
  } catch {
    return DEFAULT_STATE;
  }
}

export function usePersistentStore() {
  const [state, setState] = useState<JunaidStoreState>(loadInitialState);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
    } catch {
      // Ignore quota errors gracefully
    }
  }, [state]);

  const addMemory = (item: Omit<MemoryItem, 'id' | 'createdAt' | 'updatedAt'>) => {
    const now = new Date().toISOString();
    setState((prev) => ({
      ...prev,
      memories: [
        {
          ...item,
          id: `mem-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
          createdAt: now,
          updatedAt: now,
        },
        ...prev.memories,
      ],
    }));
  };

  const updateMemory = (id: string, patch: Partial<Pick<MemoryItem, 'title' | 'content' | 'category'>>) => {
    setState((prev) => ({
      ...prev,
      memories: prev.memories.map((m) =>
        m.id === id ? { ...m, ...patch, updatedAt: new Date().toISOString() } : m
      ),
    }));
  };

  const deleteMemory = (id: string) => {
    setState((prev) => ({
      ...prev,
      memories: prev.memories.filter((m) => m.id !== id),
    }));
  };

  const updatePreferences = (patch: Partial<AdaptivePreferences>) => {
    setState((prev) => ({
      ...prev,
      preferences: { ...prev.preferences, ...patch },
    }));
  };

  const resetPreferences = () => {
    setState((prev) => ({ ...prev, preferences: DEFAULT_PREFS }));
  };

  const addReminder = (r: Omit<ReminderItem, 'id' | 'completed' | 'notified'>) => {
    const item: ReminderItem = {
      ...r,
      id: `rem-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      completed: false,
      notified: false,
    };
    setState((prev) => ({ ...prev, reminders: [item, ...prev.reminders] }));
    return item;
  };

  const toggleReminder = (id: string) => {
    setState((prev) => ({
      ...prev,
      reminders: prev.reminders.map((r) => (r.id === id ? { ...r, completed: !r.completed } : r)),
    }));
  };

  const markReminderNotified = (id: string) => {
    setState((prev) => ({
      ...prev,
      reminders: prev.reminders.map((r) => (r.id === id ? { ...r, notified: true } : r)),
    }));
  };

  const deleteReminder = (id: string) => {
    setState((prev) => ({
      ...prev,
      reminders: prev.reminders.filter((r) => r.id !== id),
    }));
  };

  const addProductivity = (item: Omit<ProductivityItem, 'id' | 'done' | 'createdAt'>) => {
    const entry: ProductivityItem = {
      ...item,
      id: `prod-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      done: false,
      createdAt: new Date().toISOString(),
    };
    setState((prev) => ({ ...prev, productivity: [entry, ...prev.productivity] }));
    return entry;
  };

  const toggleProductivity = (id: string) => {
    setState((prev) => ({
      ...prev,
      productivity: prev.productivity.map((p) => (p.id === id ? { ...p, done: !p.done } : p)),
    }));
  };

  const deleteProductivity = (id: string) => {
    setState((prev) => ({
      ...prev,
      productivity: prev.productivity.filter((p) => p.id !== id),
    }));
  };

  const addPlan = (goal: string, steps: string[], requiresConfirmation: boolean): TaskPlan => {
    const plan: TaskPlan = {
      id: `plan-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      goal,
      steps: steps.map((s) => ({ label: s, status: 'pending' })),
      requiresConfirmation,
      status: 'ready',
      createdAt: new Date().toISOString(),
    };
    setState((prev) => ({ ...prev, plans: [plan, ...prev.plans] }));
    return plan;
  };

  const updatePlan = (id: string, updater: (p: TaskPlan) => TaskPlan) => {
    setState((prev) => ({
      ...prev,
      plans: prev.plans.map((p) => (p.id === id ? updater(p) : p)),
    }));
  };

  const setMessages = (updater: (prev: ChatMessage[]) => ChatMessage[]) => {
    setState((prev) => ({ ...prev, messages: updater(prev.messages) }));
  };

  const clearAllData = () => {
    setState(DEFAULT_STATE);
    localStorage.removeItem(STORAGE_KEY);
  };

  return {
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
  };
}
