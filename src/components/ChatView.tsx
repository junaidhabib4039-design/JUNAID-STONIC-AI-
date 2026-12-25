import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Camera,
  Check,
  Download,
  ExternalLink,
  FileText,
  Film,
  ListChecks,
  Paperclip,
  Phone,
  Send,
  ShieldAlert,
  Sparkles,
  Square,
  SwitchCamera,
  X,
} from 'lucide-react';
import type { ChatAttachment, ChatMessage, OrbState, SupportedLanguage, TaskPlan } from '../types';

interface ChatViewProps {
  messages: ChatMessage[];
  orbState: OrbState;
  plans: TaskPlan[];
  preferredLanguage: SupportedLanguage;
  onChangeLanguage: (lang: SupportedLanguage) => void;
  onSendMessage: (
    text: string,
    imageBase64?: string,
    attachments?: ChatAttachment[]
  ) => Promise<void>;
  onGenerateImage: (prompt: string) => Promise<void>;
  onStopGenerating: () => void;
  onConfirmDraft: (msgId: string) => void;
  onCancelDraft: (msgId: string) => void;
  onConfirmWorkspaceDraft: (msgId: string) => Promise<void>;
  onCancelWorkspaceDraft: (msgId: string) => void;
  onOpenPlan: (planId: string) => void;
  onBackHome: () => void;
}

const SENSITIVE_WARN = /(password|otp|pin\b|cvv|card number)/i;
const MAX_INLINE_BYTES = 14 * 1024 * 1024;

function formatBytes(bytes?: number): string {
  if (!bytes || bytes <= 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function readFileAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(new Error('Could not read file.'));
    reader.readAsDataURL(file);
  });
}

function resizeImageFile(file: File, maxDim = 1280): Promise<{ dataUrl: string; base64: string }> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    const objUrl = URL.createObjectURL(file);
    img.onload = () => {
      const largest = Math.max(img.width, img.height);
      const scale = largest > maxDim ? maxDim / largest : 1;
      const targetW = Math.max(1, Math.round(img.width * scale));
      const targetH = Math.max(1, Math.round(img.height * scale));
      const canvas = document.createElement('canvas');
      canvas.width = targetW;
      canvas.height = targetH;
      const ctx = canvas.getContext('2d');
      URL.revokeObjectURL(objUrl);
      if (!ctx) {
        reject(new Error('Canvas unavailable'));
        return;
      }
      ctx.drawImage(img, 0, 0, targetW, targetH);
      const dataUrl = canvas.toDataURL('image/jpeg', 0.84);
      resolve({ dataUrl, base64: dataUrl.replace(/^data:[^;]+;base64,/, '') });
    };
    img.onerror = () => {
      URL.revokeObjectURL(objUrl);
      reject(new Error('Invalid image file'));
    };
    img.src = objUrl;
  });
}

export function ChatView({
  messages,
  orbState,
  plans,
  preferredLanguage,
  onChangeLanguage,
  onSendMessage,
  onGenerateImage,
  onStopGenerating,
  onConfirmDraft,
  onCancelDraft,
  onConfirmWorkspaceDraft,
  onCancelWorkspaceDraft,
  onOpenPlan,
  onBackHome,
}: ChatViewProps) {
  const [input, setInput] = useState('');
  const [imageGenMode, setImageGenMode] = useState(false);
  const [cameraOpen, setCameraOpen] = useState(false);
  const [cameraFacing, setCameraFacing] = useState<'user' | 'environment'>('environment');
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [pendingAttachments, setPendingAttachments] = useState<ChatAttachment[]>([]);
  const [lightboxImage, setLightboxImage] = useState<{ url: string; name: string } | null>(null);

  const endRef = useRef<HTMLDivElement | null>(null);
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const isBusy = orbState === 'thinking' || orbState === 'acting';

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages.length, isBusy]);

  const stopCamera = useCallback(() => {
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
    if (videoRef.current) videoRef.current.srcObject = null;
    setCameraOpen(false);
  }, []);

  useEffect(() => {
    return () => {
      stopCamera();
    };
  }, [stopCamera]);

  const openRealCamera = async (overrideFacing?: 'user' | 'environment') => {
    setCameraError(null);
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;

    const facing = overrideFacing ?? cameraFacing;
    if (!navigator.mediaDevices?.getUserMedia) {
      setCameraError('Camera API is unavailable on this browser.');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: facing }, width: { ideal: 1280 }, height: { ideal: 720 } },
        audio: false,
      });
      streamRef.current = stream;
      setImageGenMode(false);
      setCameraOpen(true);
      window.requestAnimationFrame(() => {
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          videoRef.current.play().catch(() => {});
        }
      });
    } catch (err) {
      setCameraError(err instanceof Error ? `Camera error: ${err.message}` : 'Camera permission denied.');
      stopCamera();
    }
  };

  const snapPhoto = () => {
    const v = videoRef.current;
    if (!v || v.readyState < 2 || v.videoWidth === 0) return;
    const targetW = Math.min(1280, v.videoWidth);
    const targetH = Math.max(1, Math.round((targetW * v.videoHeight) / v.videoWidth));
    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.drawImage(v, 0, 0, targetW, targetH);
    const dataUrl = canvas.toDataURL('image/jpeg', 0.85);
    const base64 = dataUrl.replace(/^data:[^;]+;base64,/, '');
    const photoAttachment: ChatAttachment = {
      kind: 'image',
      name: `camera_${Date.now()}.jpg`,
      mimeType: 'image/jpeg',
      sizeBytes: Math.round((base64.length * 3) / 4),
      previewUrl: dataUrl,
      dataBase64: base64,
    };
    setPendingAttachments((prev) => [...prev.slice(0, 3), photoAttachment]);
    stopCamera();
  };

  const handleFilesSelected = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(e.target.files ?? []);
    e.target.value = '';
    if (files.length === 0) return;
    setCameraError(null);
    setImageGenMode(false);

    const added: ChatAttachment[] = [];
    for (const file of files.slice(0, 4)) {
      const mime = file.type || 'application/octet-stream';
      const lower = file.name.toLowerCase();
      const isTextLike =
        mime.startsWith('text/') ||
        mime === 'application/json' ||
        mime === 'application/xml' ||
        /\.(txt|csv|md|json|kt|java|py|js|ts|tsx|jsx|html|css|xml)$/i.test(lower);

      try {
        if (mime.startsWith('image/')) {
          const resized = await resizeImageFile(file);
          added.push({
            kind: 'image',
            name: file.name,
            mimeType: 'image/jpeg',
            sizeBytes: file.size,
            previewUrl: resized.dataUrl,
            dataBase64: resized.base64,
          });
        } else if (isTextLike && file.size <= 250_000) {
          const textContent = (await file.text()).slice(0, 32_000);
          added.push({
            kind: 'file',
            name: file.name,
            mimeType: mime,
            sizeBytes: file.size,
            textContent,
          });
        } else if (file.size <= MAX_INLINE_BYTES) {
          const dataUrl = await readFileAsDataUrl(file);
          const base64 = dataUrl.replace(/^data:[^;]+;base64,/, '');
          const kind: ChatAttachment['kind'] = mime.startsWith('video/') ? 'video' : 'file';
          added.push({
            kind,
            name: file.name,
            mimeType: mime,
            sizeBytes: file.size,
            previewUrl: kind === 'video' ? URL.createObjectURL(file) : undefined,
            dataBase64: base64,
          });
        } else {
          setCameraError(
            `${file.name} (${formatBytes(file.size)}) is over 14 MB — please pick a shorter clip or smaller file.`
          );
        }
      } catch {
        setCameraError(`Could not read ${file.name}.`);
      }
    }

    if (added.length > 0) {
      setPendingAttachments((prev) => [...prev, ...added].slice(0, 4));
    }
  };

  const removePendingAttachment = (idx: number) => {
    setPendingAttachments((prev) => prev.filter((_, i) => i !== idx));
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (isBusy) return;
    if (imageGenMode) {
      const prompt = input.trim();
      if (!prompt) return;
      setInput('');
      setImageGenMode(false);
      await onGenerateImage(prompt);
      return;
    }

    const hasAttachments = pendingAttachments.length > 0;
    const text =
      input.trim() ||
      (hasAttachments
        ? pendingAttachments[0].kind === 'image'
          ? 'Is photo ko dekh kar step-by-step solve aur explain karo.'
          : pendingAttachments[0].kind === 'video'
          ? 'Is video ko analyze karo aur batao ismein kya hai.'
          : 'Is attached file ko padh kar explain karo.'
        : '');
    if (!text) return;

    const toSend = [...pendingAttachments];
    setInput('');
    setPendingAttachments([]);
    await onSendMessage(text, undefined, toSend.length > 0 ? toSend : undefined);
  };

  const downloadImage = (url: string, name: string) => {
    const a = document.createElement('a');
    a.href = url;
    a.download = name || `JUNAID_AI_${Date.now()}.png`;
    document.body.appendChild(a);
    a.click();
    a.remove();
  };

  const hasSensitiveHint = SENSITIVE_WARN.test(input);
  const canSubmit = imageGenMode ? Boolean(input.trim()) : Boolean(input.trim() || pendingAttachments.length > 0);

  return (
    <div className="flex flex-col h-full">
      {/* Compact Header */}
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A]/90 backdrop-blur-md shrink-0">
        <button
          type="button"
          onClick={() => {
            stopCamera();
            onBackHome();
          }}
          className="min-h-[40px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="text-center">
          <div className="font-display text-sm font-semibold text-emerald-50">JUNAID AI Chat</div>
          <div className="text-[11px] text-emerald-400/80">
            {isBusy ? 'Ji Boss, soch raha hoon…' : 'Camera · Media · Files · Photo Gen'}
          </div>
        </div>

        <select
          aria-label="Chat Language"
          value={preferredLanguage}
          onChange={(e) => onChangeLanguage(e.target.value as SupportedLanguage)}
          className="min-h-[38px] bg-[#0B1510] border border-emerald-500/20 rounded-xl px-2 text-[11px] text-emerald-100 cursor-pointer"
        >
          {(['Auto', 'Hinglish', 'Hindi', 'English', 'Urdu', 'Arabic'] as SupportedLanguage[]).map((l) => (
            <option key={l} value={l} className="bg-[#060E0A] text-emerald-100">
              {l}
            </option>
          ))}
        </select>
      </div>

      {/* Messages Feed */}
      <div className="flex-1 overflow-y-auto px-4 py-4 space-y-3.5">
        {messages.length === 0 && (
          <div className="mt-8 text-center space-y-3 px-4">
            <p className="text-sm text-emerald-100/90 font-medium">
              Assalamualaikum Boss, farmaiye aaj aapki kya madad kar sakta hoon?
            </p>
            <p className="text-xs text-emerald-400/75">
              Camera se sawal snap karein, photos/videos/files bhejein, ya Sparkles daba kar yahin photo generate karein.
            </p>
            <div className="flex flex-wrap justify-center gap-2 pt-2">
              {[
                'Aaj ki taza breaking news sunao',
                'Aaj ka weather aur Bitcoin / Dollar rate kya hai?',
                'Mera Gmail aur Calendar check karo',
                'Generate image of a futuristic emerald city at night',
              ].map((prompt) => (
                <button
                  key={prompt}
                  type="button"
                  onClick={() => void onSendMessage(prompt)}
                  className="text-left text-xs px-3 py-2 rounded-xl bg-[#0B1510] border border-emerald-500/25 text-emerald-200 hover:border-emerald-400/50 transition-colors cursor-pointer"
                >
                  {prompt}
                </button>
              ))}
            </div>
          </div>
        )}

        {messages.map((msg) => {
          const isUser = msg.role === 'user';
          const linkedPlan = msg.planId ? plans.find((p) => p.id === msg.planId) : undefined;
          return (
            <div key={msg.id} className={`flex flex-col ${isUser ? 'items-end' : 'items-start'}`}>
              <div
                className={`max-w-[88%] rounded-2xl px-3.5 py-2.5 text-sm leading-relaxed ${
                  isUser
                    ? 'bg-emerald-600/25 border border-emerald-400/35 text-emerald-50'
                    : msg.error
                    ? 'bg-rose-950/60 border border-rose-500/40 text-rose-100'
                    : 'bg-[#0B1510] border border-emerald-500/20 text-emerald-50'
                }`}
              >
                {msg.toolBadges && msg.toolBadges.length > 0 && (
                  <div className="mb-1.5 text-[11px] text-emerald-300/90 font-mono-tabular">
                    {msg.toolBadges.join(' · ')}
                  </div>
                )}

                {msg.imagePreview && (
                  <img
                    src={msg.imagePreview}
                    alt="Sent photo"
                    onClick={() => setLightboxImage({ url: msg.imagePreview!, name: `photo_${msg.id}.jpg` })}
                    className="mb-2 w-full max-h-56 object-cover rounded-xl border border-emerald-500/30 cursor-pointer"
                  />
                )}

                {msg.attachments && msg.attachments.length > 0 && (
                  <div className="mb-2 space-y-2">
                    {msg.attachments.map((att, idx) => (
                      <div key={`${att.name}-${idx}`}>
                        {att.kind === 'image' && att.previewUrl ? (
                          <img
                            src={att.previewUrl}
                            alt={att.name}
                            onClick={() => setLightboxImage({ url: att.previewUrl!, name: att.name })}
                            className="w-full max-h-56 object-cover rounded-xl border border-emerald-400/35 cursor-pointer"
                          />
                        ) : att.kind === 'video' ? (
                          <div className="rounded-xl overflow-hidden border border-emerald-400/30 bg-[#050C09]">
                            {att.previewUrl ? (
                              <video src={att.previewUrl} controls className="w-full max-h-52 bg-black" />
                            ) : (
                              <div className="flex items-center gap-2 p-2.5 text-xs text-emerald-200">
                                <Film className="w-4 h-4 text-emerald-400 shrink-0" />
                                <span className="truncate">{att.name}</span>
                              </div>
                            )}
                            <div className="px-2.5 py-1 text-[10px] text-emerald-300/80 flex items-center justify-between">
                              <span className="truncate">{att.name}</span>
                              <span>{formatBytes(att.sizeBytes)}</span>
                            </div>
                          </div>
                        ) : (
                          <div className="flex items-center gap-2 p-2.5 rounded-xl bg-[#060E0A] border border-emerald-500/25">
                            <FileText className="w-4 h-4 text-emerald-400 shrink-0" />
                            <div className="min-w-0 flex-1">
                              <div className="text-xs text-emerald-100 truncate font-medium">{att.name}</div>
                              <div className="text-[10px] text-emerald-400/70">
                                {att.mimeType} {att.sizeBytes ? `· ${formatBytes(att.sizeBytes)}` : ''}
                              </div>
                            </div>
                          </div>
                        )}
                      </div>
                    ))}
                  </div>
                )}

                {msg.generatedImage && (
                  <div className="mb-2.5 space-y-2">
                    <img
                      src={msg.generatedImage}
                      alt={msg.text || 'Generated photo'}
                      onClick={() =>
                        setLightboxImage({
                          url: msg.generatedImage!,
                          name: `JUNAID_AI_${msg.id}.png`,
                        })
                      }
                      className="w-full rounded-xl border border-emerald-400/40 cursor-pointer"
                    />
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => downloadImage(msg.generatedImage!, `JUNAID_AI_${msg.id}.png`)}
                        className="px-2.5 py-1.5 rounded-lg bg-emerald-500/20 border border-emerald-400/40 text-emerald-200 text-[11px] font-medium flex items-center gap-1.5 cursor-pointer"
                      >
                        <Download className="w-3.5 h-3.5" />
                        <span>Download Photo</span>
                      </button>
                      <span className="text-[10px] text-emerald-400/65">Tap photo to view full screen</span>
                    </div>
                  </div>
                )}

                <p className="whitespace-pre-wrap break-words">
                  {msg.text || (isBusy ? 'Ji Boss…' : '')}
                </p>

                {/* Grounded Search Citations */}
                {msg.citations && msg.citations.length > 0 && (
                  <div className="mt-2.5 pt-2 border-t border-emerald-500/15 space-y-1">
                    <div className="text-[11px] text-emerald-400/80">Sources</div>
                    {msg.citations.slice(0, 4).map((c, idx) => (
                      <a
                        key={`${c.url}-${idx}`}
                        href={c.url}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="flex items-center gap-1.5 text-xs text-emerald-300 hover:underline truncate"
                      >
                        <ExternalLink className="w-3 h-3 shrink-0" />
                        <span className="truncate">{c.title || c.url}</span>
                      </a>
                    ))}
                  </div>
                )}

                {/* Communication Confirmation Card */}
                {msg.draft && (
                  <div className="mt-3 p-3 rounded-xl bg-[#060E0A] border border-emerald-500/30 space-y-2">
                    <div className="flex items-center justify-between text-xs text-emerald-300 font-medium">
                      <span>
                        {msg.draft.channel === 'call'
                          ? `Call Confirmation · ${msg.draft.recipient}`
                          : `${msg.draft.channel.toUpperCase()} Draft · ${msg.draft.recipient}`}
                      </span>
                      <span className="font-mono-tabular text-[11px] text-emerald-400/80">
                        {msg.draft.status.replace('_', ' ')}
                      </span>
                    </div>
                    {msg.draft.body && (
                      <p className="text-xs text-emerald-100/90 bg-[#0B1510] p-2 rounded-lg">
                        {msg.draft.body}
                      </p>
                    )}
                    {msg.draft.status === 'pending_confirmation' && (
                      <div className="flex gap-2 pt-1">
                        <button
                          type="button"
                          onClick={() => onConfirmDraft(msg.id)}
                          className="flex-1 min-h-[40px] rounded-lg bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                        >
                          {msg.draft.channel === 'call' ? <Phone className="w-3.5 h-3.5" /> : <Check className="w-3.5 h-3.5" />}
                          <span>{msg.draft.channel === 'call' ? 'Open Dialer' : 'Approve & Open'}</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onCancelDraft(msg.id)}
                          className="min-h-[40px] px-3 rounded-lg bg-[#0B1510] border border-emerald-500/20 text-emerald-200 text-xs flex items-center gap-1 cursor-pointer"
                        >
                          <X className="w-3.5 h-3.5" />
                          <span>Cancel</span>
                        </button>
                      </div>
                    )}
                  </div>
                )}

                {/* Google Workspace Mutation Confirmation Card */}
                {msg.workspaceDraft && (
                  <div className="mt-3 p-3 rounded-xl bg-[#060E0A] border border-emerald-400/35 space-y-2">
                    <div className="flex items-center justify-between text-xs text-emerald-300 font-semibold">
                      <span>Google Apps Confirmation · {msg.workspaceDraft.action.replace(/_/g, ' ')}</span>
                      <span className="font-mono-tabular text-[11px] text-emerald-400/80">
                        {msg.workspaceDraft.status.replace('_', ' ')}
                      </span>
                    </div>
                    <p className="text-xs text-emerald-100/90 leading-relaxed">
                      {msg.workspaceDraft.summary}
                    </p>
                    {msg.workspaceDraft.resultText && (
                      <p className="text-[11px] text-emerald-300 font-medium">
                        {msg.workspaceDraft.resultText}
                      </p>
                    )}
                    {msg.workspaceDraft.errorText && (
                      <p className="text-[11px] text-rose-300">{msg.workspaceDraft.errorText}</p>
                    )}
                    {msg.workspaceDraft.status === 'pending_confirmation' && (
                      <div className="flex gap-2 pt-1">
                        <button
                          type="button"
                          onClick={() => void onConfirmWorkspaceDraft(msg.id)}
                          className="flex-1 min-h-[40px] rounded-lg bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                        >
                          <Check className="w-3.5 h-3.5" />
                          <span>Confirm &amp; Execute</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onCancelWorkspaceDraft(msg.id)}
                          className="min-h-[40px] px-3 rounded-lg bg-[#0B1510] border border-emerald-500/20 text-emerald-200 text-xs flex items-center gap-1 cursor-pointer"
                        >
                          <X className="w-3.5 h-3.5" />
                          <span>Cancel</span>
                        </button>
                      </div>
                    )}
                  </div>
                )}

                {/* Native App Launch Action Card */}
                {msg.appLaunch && (
                  <a
                    href={msg.appLaunch.intentUrl}
                    className="mt-3 w-full text-left p-2.5 rounded-xl bg-[#060E0A] border border-emerald-400/40 hover:border-emerald-300 flex items-center justify-between gap-2 text-xs text-emerald-100"
                  >
                    <span className="truncate font-medium">
                      Open {msg.appLaunch.appName} App
                      {msg.appLaunch.searchQuery ? ` · "${msg.appLaunch.searchQuery}"` : ''}
                    </span>
                    <ExternalLink className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                  </a>
                )}

                {/* Linked Task Plan Card */}
                {linkedPlan && (
                  <button
                    type="button"
                    onClick={() => onOpenPlan(linkedPlan.id)}
                    className="mt-3 w-full text-left p-2.5 rounded-xl bg-[#060E0A] border border-emerald-500/30 hover:border-emerald-400/50 flex items-center justify-between gap-2 cursor-pointer"
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      <ListChecks className="w-4 h-4 text-emerald-400 shrink-0" />
                      <div className="truncate text-xs text-emerald-100">
                        {linkedPlan.goal} ({linkedPlan.steps.length} steps)
                      </div>
                    </div>
                    <span className="text-[11px] text-emerald-400 shrink-0">Inspect</span>
                  </button>
                )}
              </div>
              <span className="mt-1 px-1 text-[10px] text-emerald-500/60 font-mono-tabular">
                {new Date(msg.timestamp).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
              </span>
            </div>
          );
        })}
        <div ref={endRef} />
      </div>

      {/* Live Visible Camera Preview Directly Inside Chat (for solving problems clearly) */}
      {cameraOpen && (
        <div className="mx-3 mb-2 rounded-2xl overflow-hidden bg-[#050C09] border border-emerald-400/50 shadow-2xl shrink-0">
          <video
            ref={videoRef}
            autoPlay
            playsInline
            muted
            className="w-full max-h-56 object-cover bg-black"
          />
          <div className="px-3 py-2 flex items-center justify-between gap-2 bg-[#07110C]">
            <span className="text-[11px] text-emerald-300 font-medium truncate">
              Aim at your problem &amp; snap
            </span>
            <div className="flex items-center gap-1.5 shrink-0">
              <button
                type="button"
                onClick={snapPhoto}
                className="px-3.5 py-1.5 rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold cursor-pointer"
              >
                Capture
              </button>
              <button
                type="button"
                onClick={() => {
                  const next = cameraFacing === 'user' ? 'environment' : 'user';
                  setCameraFacing(next);
                  void openRealCamera(next);
                }}
                aria-label="Flip Camera"
                className="p-1.5 rounded-lg text-emerald-300 hover:bg-emerald-500/15 cursor-pointer"
              >
                <SwitchCamera className="w-4 h-4" />
              </button>
              <button
                type="button"
                onClick={stopCamera}
                aria-label="Close Camera"
                className="p-1.5 rounded-lg text-rose-300 hover:bg-rose-500/15 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Hidden Real File Picker for Photos, Videos, PDFs, & Files */}
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept="image/*,video/*,application/pdf,.txt,.csv,.json,.md,.js,.ts,.tsx,.jsx,.py,.java,.kt,.html,.css,.xml"
        onChange={(e) => void handleFilesSelected(e)}
        className="hidden"
      />

      {/* Bottom Input Bar */}
      <div className="p-2.5 border-t border-emerald-500/15 bg-[#060E0A]/95 shrink-0 space-y-2">
        {cameraError && (
          <div className="text-[11px] text-rose-200 bg-rose-950/50 border border-rose-500/30 rounded-lg px-2.5 py-1.5">
            {cameraError}
          </div>
        )}

        {imageGenMode && (
          <div className="flex items-center justify-between gap-2 text-[11px] text-emerald-200 bg-emerald-500/15 border border-emerald-400/45 rounded-xl px-2.5 py-1.5">
            <span className="flex items-center gap-1.5 font-medium">
              <Sparkles className="w-3.5 h-3.5 text-emerald-300" />
              Photo Generator active — image appears right in chat
            </span>
            <button
              type="button"
              onClick={() => setImageGenMode(false)}
              className="text-emerald-300 p-0.5 cursor-pointer"
              aria-label="Exit Photo Generator"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        )}

        {pendingAttachments.length > 0 && (
          <div className="flex gap-2 overflow-x-auto pb-0.5">
            {pendingAttachments.map((att, idx) => (
              <div
                key={`${att.name}-${idx}`}
                className="flex items-center gap-2 p-1.5 pr-2 rounded-xl bg-[#0B1510] border border-emerald-500/35 shrink-0 max-w-[230px]"
              >
                {att.kind === 'image' && att.previewUrl ? (
                  <img
                    src={att.previewUrl}
                    alt={att.name}
                    className="w-10 h-10 rounded-lg object-cover border border-emerald-400/35"
                  />
                ) : att.kind === 'video' ? (
                  <div className="w-10 h-10 rounded-lg bg-emerald-950 flex items-center justify-center border border-emerald-400/30">
                    <Film className="w-4 h-4 text-emerald-300" />
                  </div>
                ) : (
                  <div className="w-10 h-10 rounded-lg bg-emerald-950 flex items-center justify-center border border-emerald-400/30">
                    <FileText className="w-4 h-4 text-emerald-300" />
                  </div>
                )}
                <div className="min-w-0 flex-1">
                  <div className="text-[11px] text-emerald-100 truncate">{att.name}</div>
                  <div className="text-[9px] text-emerald-400/75">
                    {att.kind} {att.sizeBytes ? `· ${formatBytes(att.sizeBytes)}` : ''}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => removePendingAttachment(idx)}
                  aria-label="Remove attachment"
                  className="p-1 text-rose-300 cursor-pointer"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>
            ))}
          </div>
        )}

        {hasSensitiveHint && (
          <div className="flex items-center gap-2 text-[11px] text-amber-300 bg-amber-950/50 border border-amber-500/30 rounded-lg px-2.5 py-1.5">
            <ShieldAlert className="w-3.5 h-3.5 shrink-0" />
            <span>Do not send passwords, OTPs, or banking PINs.</span>
          </div>
        )}

        <form onSubmit={submit} className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={() => {
              if (cameraOpen) stopCamera();
              else void openRealCamera();
            }}
            aria-label={cameraOpen ? 'Close Camera' : 'Open Camera'}
            className={`min-h-[42px] min-w-[40px] rounded-xl border flex items-center justify-center cursor-pointer ${
              cameraOpen
                ? 'bg-emerald-500/20 border-emerald-400 text-emerald-300'
                : 'bg-[#0B1510] border-emerald-500/25 text-emerald-300'
            }`}
          >
            <Camera className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            aria-label="Attach Photos, Videos, or Files"
            className="min-h-[42px] min-w-[40px] rounded-xl bg-[#0B1510] border border-emerald-500/25 text-emerald-300 flex items-center justify-center cursor-pointer"
          >
            <Paperclip className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={() => {
              const trimmed = input.trim();
              if (!imageGenMode && trimmed && pendingAttachments.length === 0 && !isBusy) {
                setInput('');
                void onGenerateImage(trimmed);
              } else {
                setImageGenMode((prev) => {
                  const next = !prev;
                  if (next) setPendingAttachments([]);
                  return next;
                });
              }
            }}
            aria-label="Generate Photo in Chat"
            className={`min-h-[42px] min-w-[40px] rounded-xl border flex items-center justify-center cursor-pointer ${
              imageGenMode
                ? 'bg-emerald-500/25 border-emerald-400 text-emerald-200'
                : 'bg-[#0B1510] border-emerald-500/25 text-emerald-300'
            }`}
          >
            <Sparkles className="w-4 h-4" />
          </button>

          <input
            type="text"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder={imageGenMode ? 'Describe photo...' : 'Ji Boss, likhein...'}
            className="flex-1 min-w-0 min-h-[42px] bg-[#0B1510] border border-emerald-500/25 rounded-xl px-3 text-sm text-emerald-50 placeholder:text-emerald-500/55 focus:outline-none focus:border-emerald-400"
          />
          {isBusy ? (
            <button
              type="button"
              onClick={onStopGenerating}
              aria-label="Stop Response"
              className="min-h-[42px] min-w-[42px] rounded-xl bg-rose-900/80 border border-rose-500/40 text-rose-100 flex items-center justify-center cursor-pointer"
            >
              <Square className="w-4 h-4 fill-current" />
            </button>
          ) : (
            <button
              type="submit"
              disabled={!canSubmit}
              aria-label={imageGenMode ? 'Generate Photo' : 'Send Message'}
              className="min-h-[42px] min-w-[42px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 disabled:text-emerald-700 text-[#031009] flex items-center justify-center transition-colors cursor-pointer"
            >
              {imageGenMode ? <Sparkles className="w-4 h-4" /> : <Send className="w-4 h-4" />}
            </button>
          )}
        </form>
      </div>

      {/* Fullscreen Photo Lightbox */}
      {lightboxImage && (
        <div
          className="fixed inset-0 z-[80] bg-black/92 backdrop-blur-sm flex flex-col items-center justify-center p-4"
          onClick={() => setLightboxImage(null)}
        >
          <div className="w-full max-w-2xl flex items-center justify-between mb-3" onClick={(e) => e.stopPropagation()}>
            <button
              type="button"
              onClick={() => downloadImage(lightboxImage.url, lightboxImage.name)}
              className="px-3.5 py-2 rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center gap-1.5 cursor-pointer"
            >
              <Download className="w-4 h-4" />
              <span>Download</span>
            </button>
            <button
              type="button"
              onClick={() => setLightboxImage(null)}
              aria-label="Close Preview"
              className="p-2 rounded-xl bg-white/10 text-white cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
          <img
            src={lightboxImage.url}
            alt={lightboxImage.name}
            className="max-h-[82dvh] max-w-full rounded-xl object-contain"
            onClick={(e) => e.stopPropagation()}
          />
        </div>
      )}
    </div>
  );
}
