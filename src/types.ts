export type AppScreen =
  | 'home'
  | 'voice'
  | 'chat'
  | 'camera'
  | 'memory'
  | 'productivity'
  | 'planner'
  | 'workspace'
  | 'live'
  | 'diagrams'
  | 'settings'
  | 'android';

export type OrbState = 'idle' | 'listening' | 'thinking' | 'speaking' | 'acting';

export type SupportedLanguage = 'Auto' | 'English' | 'Hinglish' | 'Hindi' | 'Urdu' | 'Arabic';

export interface MemoryItem {
  id: string;
  category: string;
  title: string;
  content: string;
  createdAt: string;
  updatedAt: string;
}

export interface AdaptivePreferences {
  preferredLanguage: SupportedLanguage;
  responseLength: 'concise' | 'balanced' | 'detailed';
  responseSpeed?: 'fast' | 'balanced' | 'deep';
  communicationTone: 'natural' | 'casual' | 'formal';
  voiceSpeed: number;
  voiceName: string;
  voiceGender?: 'female' | 'male';
  aiVoicePreset?: 'Kore' | 'Charon';
  quietHoursEnabled: boolean;
  quietStart: string;
  quietEnd: string;
  proactiveFrequency: 'off' | 'low' | 'balanced';
  backgroundVoiceEnabled: boolean;
}

export interface ReminderItem {
  id: string;
  title: string;
  dueAt: string;
  recurrence: 'none' | 'daily' | 'weekly';
  completed: boolean;
  notified: boolean;
}

export interface ProductivityItem {
  id: string;
  kind: 'note' | 'todo' | 'project' | 'event';
  title: string;
  details?: string;
  dueDate?: string;
  done: boolean;
  createdAt: string;
}

export interface TaskPlan {
  id: string;
  goal: string;
  steps: Array<{ label: string; status: 'pending' | 'running' | 'done' | 'cancelled' }>;
  requiresConfirmation: boolean;
  status: 'ready' | 'running' | 'paused' | 'completed' | 'cancelled';
  createdAt: string;
}

export interface CommunicationDraft {
  id: string;
  channel: 'sms' | 'whatsapp' | 'call';
  recipient: string;
  body: string;
  status: 'pending_confirmation' | 'confirmed' | 'cancelled';
}

export type WorkspaceMutationKind =
  | 'send_email'
  | 'create_calendar_event'
  | 'delete_calendar_event'
  | 'create_google_task'
  | 'create_google_doc'
  | 'create_google_sheet'
  | 'delete_drive_file';

export interface WorkspaceActionDraft {
  id: string;
  action: WorkspaceMutationKind;
  summary: string;
  payload: Record<string, string>;
  status: 'pending_confirmation' | 'confirmed' | 'cancelled';
  resultText?: string;
  errorText?: string;
}

export interface ChatAttachment {
  kind: 'image' | 'video' | 'file' | 'generated_image';
  name: string;
  mimeType: string;
  sizeBytes?: number;
  previewUrl?: string;
  dataBase64?: string;
  textContent?: string;
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  timestamp: string;
  citations?: Array<{ url: string; title?: string }>;
  toolBadges?: string[];
  draft?: CommunicationDraft;
  workspaceDraft?: WorkspaceActionDraft;
  appLaunch?: {
    appName: string;
    searchQuery?: string;
    intentUrl: string;
  };
  planId?: string;
  imagePreview?: string;
  attachments?: ChatAttachment[];
  generatedImage?: string;
  error?: boolean;
}

export interface DiagramNode {
  id: string;
  label: string;
  group: string;
  description: string;
  x: number; // 0..1 normalized
  y: number; // 0..1 normalized
}

export interface DiagramEdge {
  from: string;
  to: string;
  label?: string;
}

export interface GeneratedDiagram {
  title: string;
  summary: string;
  nodes: DiagramNode[];
  edges: DiagramEdge[];
}

export interface Model3DLayer {
  name: string;
  subtitle: string;
  shape: 'plate' | 'ring' | 'core' | 'grid' | 'nodes';
  color: string;
  items: string[];
}

export interface Generated3DModel {
  title: string;
  summary: string;
  layers: Model3DLayer[];
}
