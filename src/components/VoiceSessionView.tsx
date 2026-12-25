import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Camera,
  Globe,
  Mic,
  MicOff,
  Radio,
  Send,
  SwitchCamera,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import { StonicOrb } from './StonicOrb';
import type {
  AdaptivePreferences,
  MemoryItem,
  OrbState,
  ProductivityItem,
  ReminderItem,
  SupportedLanguage,
} from '../types';

interface VoiceSessionViewProps {
  orbState: OrbState;
  setOrbState: (s: OrbState) => void;
  preferences: AdaptivePreferences;
  memories: MemoryItem[];
  reminders: ReminderItem[];
  tasks: ProductivityItem[];
  googleAccessToken?: string | null;
  onChangeLanguage: (lang: SupportedLanguage) => void;
  onChangeAiVoice: (voice: NonNullable<AdaptivePreferences['aiVoicePreset']>) => void;
  onLiveToolAction: (action: { name: string; args: Record<string, unknown> }) => void;
  onRecordVoiceTurn: (role: 'user' | 'assistant', text: string) => void;
  onSendUtterance: (
    text: string,
    signal: AbortSignal,
    onToken: (full: string) => void,
    imageBase64?: string
  ) => Promise<string>;
  onBackHome: () => void;
}

const LANG_LOCALES: Record<SupportedLanguage, string> = {
  Auto: 'hi-IN',
  English: 'en-US',
  Hinglish: 'hi-IN',
  Hindi: 'hi-IN',
  Urdu: 'ur-PK',
  Arabic: 'ar-SA',
};

const AI_VOICES: Record<'female' | 'male', NonNullable<AdaptivePreferences['aiVoicePreset']>> = {
  female: 'Kore',
  male: 'Charon',
};

const SILENCE_OBSERVATION_VARIATIONS = [
  'Look gently at Boss in the real live camera frame. Boss has been quiet—express genuine human warmth with tehzeeb ("Ji Boss", "Aap", never "tu/tum/oye"), e.g. "Boss, aap mujhse naraz hain kya? Itni der se khamosh baithe hain, baat kyu nahi kar rahe?" or an original affectionate variation.',
  'Observe Boss respectfully through the real camera (expression, mood, tiredness). Break the silence like a caring human companion with completely fresh words using "Boss" and "Aap"—notice if they look tired or lost in thought.',
  'Boss has been quiet for a few moments while the real camera is active. Speak one heartfelt, caring sentence using fresh words—ask softly if they did that work or if anything is bothering them, always saying "Boss" and "Aap".',
  'Notice Boss silently in the real camera frame. Express gentle human companionship—say you missed their voice or ask how their day is going, with pure tehzeeb and never repeating earlier wording.',
  'Greet Boss warmly on this quiet pause based on what is genuinely visible in the real camera frame, asking with adab if they need rest, water, or help with anything right now.',
];

function floatToInt16Base64(float32: Float32Array): string {
  const int16 = new Int16Array(float32.length);
  for (let i = 0; i < float32.length; i++) {
    const s = Math.max(-1, Math.min(1, float32[i]));
    int16[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
  }
  const bytes = new Uint8Array(int16.buffer);
  let binary = '';
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

function base64ToFloat32(base64: string): { samples: Float32Array; rms: number } {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  const int16 = new Int16Array(bytes.buffer);
  const float32 = new Float32Array(int16.length);
  let sumSq = 0;
  for (let i = 0; i < int16.length; i++) {
    const v = int16[i] / 32768;
    float32[i] = v;
    sumSq += v * v;
  }
  const rms = float32.length > 0 ? Math.sqrt(sumSq / float32.length) : 0;
  return { samples: float32, rms: Math.min(1, rms * 3.5) };
}

interface SpeechRecognitionInstance {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  start: () => void;
  stop: () => void;
  abort: () => void;
  onresult: ((ev: { results: ArrayLike<{ isFinal: boolean; 0: { transcript: string } }> }) => void) | null;
  onerror: ((ev: { error: string }) => void) | null;
  onend: (() => void) | null;
}

export function VoiceSessionView({
  orbState,
  setOrbState,
  preferences,
  memories,
  reminders,
  tasks,
  googleAccessToken,
  onChangeLanguage,
  onChangeAiVoice,
  onLiveToolAction,
  onRecordVoiceTurn,
  onSendUtterance,
  onBackHome,
}: VoiceSessionViewProps) {
  const [voiceModeType, setVoiceModeType] = useState<'live' | 'turn'>('live');
  const [sessionActive, setSessionActive] = useState(false);
  const [connecting, setConnecting] = useState(false);
  const [ttsMuted, setTtsMuted] = useState(false);
  const [userTranscript, setUserTranscript] = useState('');
  const [aiTranscript, setAiTranscript] = useState('');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [audioLevel, setAudioLevel] = useState(0);
  const [quickText, setQuickText] = useState('');

  // Real Hardware Camera State (Viewfinder-Free: video stays off-screen)
  const [visionActive, setVisionActive] = useState(false);
  const [cameraFacing, setCameraFacing] = useState<'user' | 'environment'>('user');
  const [cameraResolution, setCameraResolution] = useState<string>('');
  const [framesSent, setFramesSent] = useState(0);
  const [visionCheckingNow, setVisionCheckingNow] = useState(false);

  // Refs to prevent stale closures inside AudioContext/WebSocket callbacks
  const wsRef = useRef<WebSocket | null>(null);
  const inputAudioCtxRef = useRef<AudioContext | null>(null);
  const outputAudioCtxRef = useRef<AudioContext | null>(null);
  const processorRef = useRef<ScriptProcessorNode | null>(null);
  const mediaStreamRef = useRef<MediaStream | null>(null);
  const visionStreamRef = useRef<MediaStream | null>(null);
  const visionVideoRef = useRef<HTMLVideoElement | null>(null);
  const visionTimerRef = useRef<number | null>(null);
  const nextStartTimeRef = useRef<number>(0);
  const activeSourcesRef = useRef<Set<AudioBufferSourceNode>>(new Set());
  const ttsMutedRef = useRef<boolean>(ttsMuted);
  const sessionActiveRef = useRef<boolean>(sessionActive);
  const visionActiveRef = useRef<boolean>(visionActive);
  const userTranscriptRef = useRef<string>('');
  const aiTranscriptRef = useRef<string>('');

  // Turn-based fallback refs
  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const turnAbortRef = useRef<AbortController | null>(null);
  const turnAudioElRef = useRef<HTMLAudioElement | null>(null);

  // Silence camera check-in timing refs
  const lastActivityMsRef = useRef<number>(Date.now());
  const lastSilenceCheckInMsRef = useRef<number>(0);
  const silenceVariationIdxRef = useRef<number>(0);
  const googleTokenRef = useRef<string | null | undefined>(googleAccessToken);

  useEffect(() => {
    ttsMutedRef.current = ttsMuted;
  }, [ttsMuted]);

  useEffect(() => {
    sessionActiveRef.current = sessionActive;
  }, [sessionActive]);

  useEffect(() => {
    visionActiveRef.current = visionActive;
  }, [visionActive]);

  useEffect(() => {
    googleTokenRef.current = googleAccessToken;
    if (wsRef.current?.readyState === WebSocket.OPEN) {
      wsRef.current.send(
        JSON.stringify({ type: 'update_google_token', googleAccessToken: googleAccessToken || '' })
      );
    }
  }, [googleAccessToken]);

  const stopPlaybackQueue = useCallback(() => {
    activeSourcesRef.current.forEach((src) => {
      try {
        src.stop();
      } catch {
        // ignore
      }
    });
    activeSourcesRef.current.clear();
    nextStartTimeRef.current = 0;
    if (turnAudioElRef.current) {
      turnAudioElRef.current.pause();
      turnAudioElRef.current = null;
    }
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
  }, []);

  const captureRealCameraFrame = useCallback((): string | null => {
    const video = visionVideoRef.current;
    if (!video || video.readyState < 2 || video.videoWidth === 0 || video.videoHeight === 0) {
      return null;
    }
    const targetW = Math.min(640, video.videoWidth);
    const targetH = Math.max(1, Math.round((targetW * video.videoHeight) / video.videoWidth));
    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.drawImage(video, 0, 0, targetW, targetH);
    return canvas.toDataURL('image/jpeg', 0.72);
  }, []);

  const stopVisionPresence = useCallback(() => {
    if (visionTimerRef.current !== null) {
      window.clearInterval(visionTimerRef.current);
      visionTimerRef.current = null;
    }
    visionStreamRef.current?.getTracks().forEach((t) => t.stop());
    visionStreamRef.current = null;
    if (visionVideoRef.current) {
      visionVideoRef.current.srcObject = null;
    }
    setVisionActive(false);
    setCameraResolution('');
    setFramesSent(0);
  }, []);

  const startVisionPresence = useCallback(
    async (overrideFacing?: 'user' | 'environment') => {
      setErrorMsg(null);
      if (visionTimerRef.current !== null) {
        window.clearInterval(visionTimerRef.current);
        visionTimerRef.current = null;
      }
      visionStreamRef.current?.getTracks().forEach((t) => t.stop());
      visionStreamRef.current = null;

      const desiredFacing = overrideFacing ?? cameraFacing;
      if (!navigator.mediaDevices?.getUserMedia) {
        setErrorMsg('Real camera API is unavailable in this browser.');
        return;
      }

      try {
        const camStream = await navigator.mediaDevices.getUserMedia({
          video: {
            facingMode: { ideal: desiredFacing },
            width: { ideal: 640 },
            height: { ideal: 480 },
          },
          audio: false,
        });
        visionStreamRef.current = camStream;
        setVisionActive(true);
        setFramesSent(0);
        lastActivityMsRef.current = Date.now();

        // Bind stream on next paint once <video> mounts
        window.requestAnimationFrame(() => {
          const v = visionVideoRef.current;
          if (!v) return;
          v.srcObject = camStream;
          v.onloadedmetadata = () => {
            if (v.videoWidth > 0 && v.videoHeight > 0) {
              setCameraResolution(`${v.videoWidth}x${v.videoHeight}`);
            }
          };
          v.play().catch(() => {});
        });

        visionTimerRef.current = window.setInterval(() => {
          const v = visionVideoRef.current;
          if (v && v.videoWidth > 0 && !cameraResolution) {
            setCameraResolution(`${v.videoWidth}x${v.videoHeight}`);
          }
          const ws = wsRef.current;
          if (!ws || ws.readyState !== WebSocket.OPEN) return;
          const dataUrl = captureRealCameraFrame();
          if (!dataUrl) return;
          ws.send(JSON.stringify({ type: 'video', video: dataUrl }));
          setFramesSent((n) => n + 1);
        }, 1000);
      } catch (err) {
        setErrorMsg(
          err instanceof Error
            ? `Real camera error: ${err.message}`
            : 'Camera permission was denied or hardware is unavailable.'
        );
        stopVisionPresence();
      }
    },
    [cameraFacing, cameraResolution, captureRealCameraFrame, stopVisionPresence]
  );

  // Gemini Neural TTS helper (gemini-3.8-flash-lite-tts) with seamless chunking for full answers
  const speakViaGeminiTts = useCallback(
    async (text: string, onDone?: () => void) => {
      if (ttsMutedRef.current) {
        onDone?.();
        return;
      }
      const cleanFull = text.replace(/[*_`#]/g, '').trim();
      if (!cleanFull) {
        onDone?.();
        return;
      }

      // Split into sentence-aligned chunks (~850 chars) so TTS generates fast, prefetches ahead, and NEVER cuts off halfway
      const splitIntoSpeechChunks = (src: string, maxLen: number): string[] => {
        const out: string[] = [];
        let remaining = src.trim();
        while (remaining.length > maxLen) {
          const slice = remaining.slice(0, maxLen);
          const lastBreak = Math.max(
            slice.lastIndexOf('. '),
            slice.lastIndexOf('। '),
            slice.lastIndexOf('۔ '),
            slice.lastIndexOf('? '),
            slice.lastIndexOf('! '),
            slice.lastIndexOf('\n'),
            slice.lastIndexOf(', '),
            slice.lastIndexOf(' ')
          );
          const cut = lastBreak > Math.floor(maxLen * 0.25) ? lastBreak + 1 : maxLen;
          const part = remaining.slice(0, cut).trim();
          if (part) out.push(part);
          remaining = remaining.slice(cut).trim();
        }
        if (remaining) out.push(remaining);
        return out;
      };

      const activeGender: 'female' | 'male' = preferences.voiceGender === 'male' ? 'male' : 'female';
      const activeVoiceName = AI_VOICES[activeGender];
      const hasDevanagari = /[\u0900-\u097F]/.test(cleanFull);
      const hasArabic = /[\u0600-\u06FF]/.test(cleanFull);
      const hasHinglish =
        /\b(kya|hai|hain|hoon|karunga|karungi|raha|rahi|bataunga|bataungi|aap|aapka|aapki|aapke|mera|meri|mere|mujhe|nahi|haan|theek|bilkul|zaroor|abhi|accha|karo|batao|kholo|shukriya|meherbani|mein)\b/i.test(
          cleanFull
        );
      const activeLang = hasDevanagari
        ? 'hi-IN'
        : hasArabic
        ? preferences.preferredLanguage === 'Arabic'
          ? 'ar-SA'
          : 'ur-PK'
        : hasHinglish
        ? 'hi-IN'
        : LANG_LOCALES[preferences.preferredLanguage] || 'en-US';
      const chunks = splitIntoSpeechChunks(cleanFull, 850);

      setOrbState('speaking');
      lastActivityMsRef.current = Date.now();

      const pickBrowserVoice = (langCode: string, gender: 'female' | 'male') => {
        if (typeof window === 'undefined' || !('speechSynthesis' in window)) return null;
        const voices = window.speechSynthesis.getVoices() || [];
        if (voices.length === 0) return null;
        const prefix = langCode.split('-')[0].toLowerCase();
        const sameLang = voices.filter((v) => v.lang.toLowerCase().startsWith(prefix));
        const pool = sameLang.length > 0 ? sameLang : voices;
        const maleHints = /male|man|daniel|david|mark|alex|rishi|hemant|prabhat|madhur|ravi|george|aaron|guy/i;
        const femaleHints = /female|woman|zira|samantha|karen|veena|lekha|swara|heera|kalpana|aria|jenny|neerja|tessa/i;
        if (gender === 'male') {
          return pool.find((v) => maleHints.test(v.name) && !femaleHints.test(v.name)) || null;
        }
        return pool.find((v) => femaleHints.test(v.name)) || null;
      };

      const finishAll = () => {
        lastActivityMsRef.current = Date.now();
        setOrbState(sessionActiveRef.current ? 'listening' : 'idle');
        onDone?.();
      };

      const fetchChunkAudio = async (chunk: string) => {
        const res = await fetch('/api/tts', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            text: chunk,
            voice: activeVoiceName,
            language: activeLang,
          }),
        });
        const data = await res.json();
        if (!res.ok || !data.audioBase64) throw new Error(data.message || 'TTS error');
        return { audioBase64: data.audioBase64 as string, mimeType: (data.mimeType as string) || 'audio/wav' };
      };

      const speakWithBrowserFallback = (textChunk: string): Promise<void> =>
        new Promise((resolve) => {
          if (typeof window === 'undefined' || !('speechSynthesis' in window)) {
            resolve();
            return;
          }
          const subChunks = splitIntoSpeechChunks(textChunk, 180);
          let subIdx = 0;
          const picked = pickBrowserVoice(activeLang, activeGender);
          // Prevent Chrome's 15-second speechSynthesis auto-pause bug
          const keepAlive = window.setInterval(() => {
            try {
              if (window.speechSynthesis.speaking && !window.speechSynthesis.paused) {
                window.speechSynthesis.pause();
                window.speechSynthesis.resume();
              }
            } catch {
              // ignore
            }
          }, 9500);

          const cleanup = () => {
            window.clearInterval(keepAlive);
            resolve();
          };

          const playSub = () => {
            if (ttsMutedRef.current || subIdx >= subChunks.length) {
              cleanup();
              return;
            }
            const utter = new SpeechSynthesisUtterance(subChunks[subIdx++]);
            utter.lang = activeLang;
            utter.rate = preferences.voiceSpeed || 1.0;
            if (picked) {
              utter.voice = picked;
              utter.pitch = activeGender === 'female' ? 1.04 : 0.96;
            } else {
              utter.pitch = activeGender === 'female' ? 1.12 : 0.88;
            }
            utter.onend = () => playSub();
            utter.onerror = () => playSub();
            window.speechSynthesis.speak(utter);
          };

          playSub();
        });

      // Kick off prefetch of chunk 0 immediately; prefetch next chunk while current chunk plays
      let nextFetchPromise: Promise<{ audioBase64: string; mimeType: string }> | null =
        chunks.length > 0 ? fetchChunkAudio(chunks[0]) : null;

      for (let idx = 0; idx < chunks.length; idx++) {
        if (ttsMutedRef.current) break;
        const currentPromise = nextFetchPromise ?? fetchChunkAudio(chunks[idx]);
        nextFetchPromise = idx + 1 < chunks.length ? fetchChunkAudio(chunks[idx + 1]) : null;
        try {
          const { audioBase64, mimeType } = await currentPromise;
          if (ttsMutedRef.current) break;
          await new Promise<void>((resolve) => {
            const audio = new Audio(`data:${mimeType};base64,${audioBase64}`);
            audio.playbackRate = preferences.voiceSpeed || 1.0;
            turnAudioElRef.current = audio;
            audio.onended = () => resolve();
            audio.onerror = () => resolve();
            audio.play().catch(() => resolve());
          });
        } catch {
          if (ttsMutedRef.current) break;
          await speakWithBrowserFallback(chunks[idx]);
        }
      }
      turnAudioElRef.current = null;
      finishAll();
    },
    [
      preferences.voiceGender,
      preferences.aiVoicePreset,
      preferences.preferredLanguage,
      preferences.voiceSpeed,
      setOrbState,
    ]
  );

  // Instant Real Camera Check ("Look at Boss & Reply Now")
  const lookAtCameraNow = useCallback(async () => {
    const frame = captureRealCameraFrame();
    if (!frame) {
      setErrorMsg('Camera is warming up — wait a moment and tap Look Now again.');
      return;
    }
    setErrorMsg(null);

    if (voiceModeType === 'live' && wsRef.current?.readyState === WebSocket.OPEN) {
      wsRef.current.send(JSON.stringify({ type: 'video', video: frame }));
      wsRef.current.send(
        JSON.stringify({
          type: 'text',
          text: `[Real Camera Snapshot]: Boss asked you to look closely at the real camera frame just captured. Describe strictly what you genuinely see, addressing Boss with full tehzeeb ("Ji Boss", "Aap") in ${
            preferences.preferredLanguage === 'Auto' ? 'polite Hinglish' : preferences.preferredLanguage
          }.`,
        })
      );
      setFramesSent((n) => n + 1);
      return;
    }

    setVisionCheckingNow(true);
    setOrbState('thinking');
    try {
      const res = await fetch('/api/vision', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          imageBase64: frame,
          prompt:
            'Look at this real camera photo of Boss. Address them respectfully as Boss with warm tehzeeb ("Ji Boss", "Aap"), and concisely describe what you genuinely observe.',
          languageHint:
            preferences.preferredLanguage === 'Auto' ? 'Hinglish' : preferences.preferredLanguage,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || 'Vision check failed.');
      const analysis = String(data.analysis || '').trim();
      if (analysis) {
        setAiTranscript(analysis);
        onRecordVoiceTurn('assistant', analysis);
        await speakViaGeminiTts(analysis);
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Unable to analyze camera frame.');
      setOrbState('idle');
    } finally {
      setVisionCheckingNow(false);
    }
  }, [
    captureRealCameraFrame,
    onRecordVoiceTurn,
    preferences.preferredLanguage,
    setOrbState,
    speakViaGeminiTts,
    voiceModeType,
  ]);

  // Spontaneous Camera Silence Check-In (works in Live Duplex AND Turn-Based Voice when Camera is active):
  useEffect(() => {
    if (!sessionActive || !visionActive) return;
    const timer = window.setInterval(async () => {
      if (activeSourcesRef.current.size > 0 || turnAudioElRef.current) {
        lastActivityMsRef.current = Date.now();
        return;
      }
      const now = Date.now();
      const silenceMs = now - lastActivityMsRef.current;
      const sinceLastCheckInMs = now - lastSilenceCheckInMsRef.current;
      if (silenceMs < 12_000 || sinceLastCheckInMs < 24_000) return;

      lastSilenceCheckInMsRef.current = now;
      lastActivityMsRef.current = now;
      const idx = silenceVariationIdxRef.current % SILENCE_OBSERVATION_VARIATIONS.length;
      silenceVariationIdxRef.current += 1;
      const cue = SILENCE_OBSERVATION_VARIATIONS[idx];
      const langTarget =
        preferences.preferredLanguage === 'Auto' ? 'polite Hinglish' : preferences.preferredLanguage;

      if (voiceModeType === 'live' && wsRef.current?.readyState === WebSocket.OPEN) {
        const freshFrame = captureRealCameraFrame();
        if (freshFrame) {
          wsRef.current.send(JSON.stringify({ type: 'video', video: freshFrame }));
          setFramesSent((n) => n + 1);
        }
        wsRef.current.send(
          JSON.stringify({
            type: 'text',
            text: `[System Spontaneous Camera Silence Check-In]: ${cue} Speak in ${langTarget} with pure tehzeeb ("Ji Boss", "Aap", never "tu/tum/oye"). Do not repeat wording from previous turns.`,
          })
        );
      } else if (voiceModeType === 'turn') {
        const freshFrame = captureRealCameraFrame();
        if (!freshFrame) return;
        try {
          const res = await fetch('/api/vision', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
              imageBase64: freshFrame,
              prompt: `${cue} Respond in 1 brief, heartfelt, varied sentence in ${langTarget} addressing the user strictly as "Boss" with respectful tehzeeb ("Aap", "Ji Boss").`,
              languageHint: langTarget,
            }),
          });
          const data = await res.json();
          const line = String(data.analysis || '').trim();
          if (line && sessionActiveRef.current) {
            setAiTranscript(line);
            onRecordVoiceTurn('assistant', line);
            await speakViaGeminiTts(line);
          }
        } catch {
          // ignore transient check-in error
        }
      }
    }, 2000);
    return () => window.clearInterval(timer);
  }, [
    captureRealCameraFrame,
    onRecordVoiceTurn,
    preferences.preferredLanguage,
    sessionActive,
    speakViaGeminiTts,
    visionActive,
    voiceModeType,
  ]);

  const stopAllVoice = useCallback(() => {
    setConnecting(false);
    setSessionActive(false);
    sessionActiveRef.current = false;

    turnAbortRef.current?.abort();
    turnAbortRef.current = null;
    try {
      recognitionRef.current?.abort();
    } catch {
      // ignore
    }
    recognitionRef.current = null;

    if (wsRef.current) {
      try {
        wsRef.current.close();
      } catch {
        // ignore
      }
      wsRef.current = null;
    }

    if (processorRef.current) {
      processorRef.current.disconnect();
      processorRef.current.onaudioprocess = null;
      processorRef.current = null;
    }

    mediaStreamRef.current?.getTracks().forEach((t) => t.stop());
    mediaStreamRef.current = null;

    if (inputAudioCtxRef.current) {
      inputAudioCtxRef.current.close().catch(() => {});
      inputAudioCtxRef.current = null;
    }

    stopPlaybackQueue();

    if (outputAudioCtxRef.current) {
      outputAudioCtxRef.current.close().catch(() => {});
      outputAudioCtxRef.current = null;
    }

    setAudioLevel(0);
    setOrbState('idle');
  }, [setOrbState, stopPlaybackQueue]);

  useEffect(() => {
    return () => {
      stopAllVoice();
      stopVisionPresence();
    };
  }, [stopAllVoice, stopVisionPresence]);

  const schedulePcmChunk = useCallback(
    (base64Pcm: string) => {
      if (ttsMutedRef.current) return;
      const outCtx = outputAudioCtxRef.current;
      if (!outCtx) return;
      if (outCtx.state === 'suspended') {
        outCtx.resume().catch(() => {});
      }

      const { samples, rms } = base64ToFloat32(base64Pcm);
      if (samples.length === 0) return;

      const buffer = outCtx.createBuffer(1, samples.length, 24000);
      buffer.getChannelData(0).set(samples);

      const src = outCtx.createBufferSource();
      src.buffer = buffer;
      src.connect(outCtx.destination);

      const now = outCtx.currentTime;
      const startAt = Math.max(now + 0.01, nextStartTimeRef.current);
      nextStartTimeRef.current = startAt + buffer.duration;

      activeSourcesRef.current.add(src);
      setOrbState('speaking');
      setAudioLevel(rms);

      src.onended = () => {
        activeSourcesRef.current.delete(src);
        if (activeSourcesRef.current.size === 0 && sessionActiveRef.current) {
          setOrbState('listening');
          setAudioLevel(0);
        }
      };
      src.start(startAt);
    },
    [setOrbState]
  );

  const startLiveVoiceSession = useCallback(async () => {
    stopAllVoice();
    setErrorMsg(null);
    setConnecting(true);
    setUserTranscript('');
    setAiTranscript('');
    userTranscriptRef.current = '';
    aiTranscriptRef.current = '';

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: true,
        },
      });
      mediaStreamRef.current = stream;

      const inputCtx = new AudioContext({ sampleRate: 16000 });
      const outputCtx = new AudioContext({ sampleRate: 24000 });
      inputAudioCtxRef.current = inputCtx;
      outputAudioCtxRef.current = outputCtx;
      nextStartTimeRef.current = 0;

      const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
      const ws = new WebSocket(`${proto}//${window.location.host}/live`);
      wsRef.current = ws;

      ws.onopen = () => {
        lastActivityMsRef.current = Date.now();
        ws.send(
          JSON.stringify({
            type: 'start',
            voiceName: preferences.voiceGender === 'male' ? AI_VOICES.male : AI_VOICES.female,
            googleAccessToken: googleTokenRef.current || undefined,
            context: {
              workspaceConnected: Boolean(googleTokenRef.current),
              voiceGender: preferences.voiceGender === 'male' ? 'male' : 'female',
              languageHint:
                preferences.preferredLanguage === 'Auto' ? undefined : preferences.preferredLanguage,
              memories: memories.map((m) => ({
                category: m.category,
                title: m.title,
                content: m.content,
              })),
              preferences: {
                preferredLanguage: preferences.preferredLanguage,
                responseLength: preferences.responseLength,
                communicationTone: preferences.communicationTone,
                voiceGender: preferences.voiceGender === 'male' ? 'male' : 'female',
              },
              reminders: reminders.map((r) => ({
                title: r.title,
                dueAt: r.dueAt,
                completed: r.completed,
              })),
              tasks: tasks.map((t) => ({
                kind: t.kind,
                title: t.title,
                done: t.done,
              })),
            },
          })
        );
      };

      ws.onmessage = (ev) => {
        const msg = JSON.parse(ev.data) as {
          type: string;
          data?: string;
          text?: string;
          message?: string;
          name?: string;
          args?: Record<string, unknown>;
        };

        if (msg.type === 'ready') {
          setConnecting(false);
          setSessionActive(true);
          sessionActiveRef.current = true;
          setOrbState('listening');

          const source = inputCtx.createMediaStreamSource(stream);
          const processor = inputCtx.createScriptProcessor(2048, 1, 1);
          processorRef.current = processor;

          processor.onaudioprocess = (e) => {
            if (ws.readyState !== WebSocket.OPEN) return;
            const channel = e.inputBuffer.getChannelData(0);
            let sum = 0;
            for (let i = 0; i < channel.length; i++) sum += channel[i] * channel[i];
            const rms = Math.sqrt(sum / channel.length);
            if (activeSourcesRef.current.size === 0) {
              setAudioLevel(Math.min(1, rms * 5));
              if (rms > 0.025) {
                lastActivityMsRef.current = Date.now();
              }
            }
            const base64Audio = floatToInt16Base64(channel);
            ws.send(JSON.stringify({ type: 'audio', audio: base64Audio }));
          };

          source.connect(processor);
          processor.connect(inputCtx.destination);
        } else if (msg.type === 'audio' && msg.data) {
          lastActivityMsRef.current = Date.now();
          schedulePcmChunk(msg.data);
        } else if (msg.type === 'inputTranscript' && msg.text) {
          lastActivityMsRef.current = Date.now();
          userTranscriptRef.current = (userTranscriptRef.current + ' ' + msg.text).trim();
          setUserTranscript(userTranscriptRef.current);
        } else if (msg.type === 'outputTranscript' && msg.text) {
          lastActivityMsRef.current = Date.now();
          aiTranscriptRef.current = aiTranscriptRef.current + msg.text;
          setAiTranscript(aiTranscriptRef.current);
        } else if (msg.type === 'interrupted') {
          lastActivityMsRef.current = Date.now();
          stopPlaybackQueue();
          setOrbState('listening');
        } else if (msg.type === 'turnComplete') {
          lastActivityMsRef.current = Date.now();
          if (userTranscriptRef.current.trim()) {
            onRecordVoiceTurn('user', userTranscriptRef.current.trim());
            userTranscriptRef.current = '';
          }
          if (aiTranscriptRef.current.trim()) {
            onRecordVoiceTurn('assistant', aiTranscriptRef.current.trim());
            aiTranscriptRef.current = '';
          }
        } else if (msg.type === 'tool_action' && msg.name) {
          setOrbState('acting');
          onLiveToolAction({ name: msg.name, args: msg.args ?? {} });
        } else if (msg.type === 'error') {
          setErrorMsg(msg.message || 'Live AI voice encountered an error.');
          setConnecting(false);
        } else if (msg.type === 'closed') {
          stopAllVoice();
        }
      };

      ws.onerror = () => {
        setErrorMsg('Live WebSocket connection failed. Try Turn-Based Voice mode below.');
        stopAllVoice();
      };

      ws.onclose = () => {
        if (sessionActiveRef.current) {
          stopAllVoice();
        }
      };
    } catch (err) {
      setConnecting(false);
      setErrorMsg(
        err instanceof Error
          ? `Microphone unavailable: ${err.message}`
          : 'Could not start microphone for Live Voice.'
      );
      stopAllVoice();
    }
  }, [
    memories,
    onLiveToolAction,
    onRecordVoiceTurn,
    preferences.voiceGender,
    preferences.aiVoicePreset,
    preferences.communicationTone,
    preferences.preferredLanguage,
    preferences.responseLength,
    reminders,
    schedulePcmChunk,
    setOrbState,
    stopAllVoice,
    stopPlaybackQueue,
    tasks,
  ]);

  const startTurnListenRef = useRef<(() => void) | null>(null);

  const startTurnBasedListen = useCallback(() => {
    setErrorMsg(null);
    stopPlaybackQueue();

    const SpeechCtor =
      (window as unknown as Record<string, new () => SpeechRecognitionInstance>).SpeechRecognition ||
      (window as unknown as Record<string, new () => SpeechRecognitionInstance>).webkitSpeechRecognition;

    if (!SpeechCtor) {
      setErrorMsg('Browser SpeechRecognition is unavailable. Use Live Voice mode or type below.');
      return;
    }

    const rec = new SpeechCtor();
    rec.lang = LANG_LOCALES[preferences.preferredLanguage] || 'hi-IN';
    rec.continuous = false;
    rec.interimResults = true;
    recognitionRef.current = rec;

    let finalSpoken = '';
    rec.onresult = (ev) => {
      let interim = '';
      for (let i = 0; i < ev.results.length; i++) {
        const r = ev.results[i];
        if (r.isFinal) finalSpoken += r[0].transcript + ' ';
        else interim += r[0].transcript;
      }
      lastActivityMsRef.current = Date.now();
      setUserTranscript((finalSpoken + interim).trim());
    };

    rec.onerror = (ev) => {
      if (ev.error === 'aborted') return;
      if (ev.error === 'no-speech' && sessionActiveRef.current) {
        setTimeout(() => startTurnListenRef.current?.(), 300);
        return;
      }
      setErrorMsg(`Mic error: ${ev.error}`);
      setSessionActive(false);
      setOrbState('idle');
    };

    rec.onend = async () => {
      const text = finalSpoken.trim();
      if (!text) {
        if (sessionActiveRef.current) startTurnListenRef.current?.();
        return;
      }
      setOrbState('thinking');
      setAiTranscript('');
      lastActivityMsRef.current = Date.now();
      const controller = new AbortController();
      turnAbortRef.current = controller;
      const snapshot = visionActiveRef.current ? captureRealCameraFrame() ?? undefined : undefined;
      try {
        const reply = await onSendUtterance(
          text,
          controller.signal,
          (acc) => setAiTranscript(acc),
          snapshot
        );
        if (!controller.signal.aborted && reply) {
          setAiTranscript(reply);
          await speakViaGeminiTts(reply, () => {
            if (sessionActiveRef.current) startTurnListenRef.current?.();
          });
        }
      } catch (err) {
        if ((err as Error).name !== 'AbortError') {
          setErrorMsg(err instanceof Error ? err.message : 'Voice reply failed.');
          setOrbState('idle');
        }
      }
    };

    setSessionActive(true);
    sessionActiveRef.current = true;
    lastActivityMsRef.current = Date.now();
    setOrbState('listening');
    rec.start();
  }, [
    captureRealCameraFrame,
    onSendUtterance,
    preferences.preferredLanguage,
    setOrbState,
    speakViaGeminiTts,
    stopPlaybackQueue,
  ]);

  useEffect(() => {
    startTurnListenRef.current = startTurnBasedListen;
  }, [startTurnBasedListen]);

  const toggleVoiceSession = () => {
    if (sessionActive || connecting) {
      stopAllVoice();
    } else if (voiceModeType === 'live') {
      startLiveVoiceSession();
    } else {
      startTurnBasedListen();
    }
  };

  const sendLivePromptOrSpeak = async (e: React.FormEvent) => {
    e.preventDefault();
    const text = quickText.trim();
    if (!text) return;
    setQuickText('');
    setUserTranscript(text);
    lastActivityMsRef.current = Date.now();

    if (voiceModeType === 'live' && wsRef.current?.readyState === WebSocket.OPEN) {
      const snap = visionActiveRef.current ? captureRealCameraFrame() : null;
      if (snap) {
        wsRef.current.send(JSON.stringify({ type: 'video', video: snap }));
      }
      wsRef.current.send(JSON.stringify({ type: 'text', text }));
    } else {
      setOrbState('thinking');
      const controller = new AbortController();
      turnAbortRef.current = controller;
      const snap = visionActiveRef.current ? captureRealCameraFrame() ?? undefined : undefined;
      try {
        const reply = await onSendUtterance(
          text,
          controller.signal,
          (acc) => setAiTranscript(acc),
          snap
        );
        setAiTranscript(reply);
        await speakViaGeminiTts(reply);
      } catch (err) {
        setErrorMsg(err instanceof Error ? err.message : 'Failed to generate voice response.');
        setOrbState('idle');
      }
    }
  };

  return (
    <div className="flex flex-col h-full justify-between px-4 pt-3 pb-4">
      {/* Compact Voice Top Bar */}
      <div className="flex items-center justify-between gap-2 shrink-0">
        <button
          type="button"
          onClick={() => {
            stopAllVoice();
            stopVisionPresence();
            onBackHome();
          }}
          className="min-h-[42px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 hover:border-emerald-400/40 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="flex items-center gap-1.5">
          <div className="flex items-center gap-1 bg-[#0B1510] border border-emerald-500/20 rounded-xl px-2 min-h-[40px]">
            <Globe className="w-3.5 h-3.5 text-emerald-400" />
            <select
              aria-label="Voice Language"
              value={preferences.preferredLanguage}
              onChange={(e) => {
                const nextLang = e.target.value as SupportedLanguage;
                onChangeLanguage(nextLang);
                if (wsRef.current?.readyState === WebSocket.OPEN) {
                  wsRef.current.send(
                    JSON.stringify({
                      type: 'text',
                      text: `[System: Boss selected ${nextLang}. Address the user respectfully as Boss with warm tehzeeb in ${nextLang} from now on.]`,
                    })
                  );
                }
              }}
              className="bg-transparent text-xs text-emerald-100 focus:outline-none cursor-pointer"
            >
              {(['Auto', 'Hinglish', 'Hindi', 'English', 'Urdu', 'Arabic'] as SupportedLanguage[]).map((l) => (
                <option key={l} value={l} className="bg-[#060E0A] text-emerald-100">
                  {l}
                </option>
              ))}
            </select>
          </div>

          {/* Always-Accessible Real Camera Toggle */}
          <button
            type="button"
            onClick={() => {
              if (visionActive) stopVisionPresence();
              else void startVisionPresence();
            }}
            aria-label={visionActive ? 'Turn Off Real Camera' : 'Turn On Real Camera'}
            className={`min-h-[40px] min-w-[40px] rounded-xl border flex items-center justify-center cursor-pointer ${
              visionActive
                ? 'bg-emerald-500/20 border-emerald-400 text-emerald-300'
                : 'bg-[#0B1510] border-emerald-500/20 text-emerald-200'
            }`}
          >
            <Camera className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={() => {
              if (!ttsMuted) stopPlaybackQueue();
              setTtsMuted((v) => !v);
            }}
            aria-label={ttsMuted ? 'Unmute AI Voice' : 'Mute AI Voice'}
            className="min-h-[40px] min-w-[40px] rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center justify-center cursor-pointer"
          >
            {ttsMuted ? <VolumeX className="w-4 h-4 text-rose-400" /> : <Volume2 className="w-4 h-4 text-emerald-400" />}
          </button>
        </div>
      </div>

      {/* Mode Switch: Live Duplex vs Turn-Based Neural TTS */}
      <div className="mt-2.5 grid grid-cols-2 gap-1 p-1 rounded-xl bg-[#0B1510] border border-emerald-500/15 shrink-0">
        <button
          type="button"
          onClick={() => {
            if (sessionActive) stopAllVoice();
            setVoiceModeType('live');
          }}
          className={`min-h-[36px] rounded-lg text-xs font-semibold flex items-center justify-center gap-1.5 transition-colors cursor-pointer ${
            voiceModeType === 'live' ? 'bg-emerald-500 text-[#031009]' : 'text-emerald-200'
          }`}
        >
          <Radio className="w-3.5 h-3.5" />
          <span>Live 2-Way AI Voice</span>
        </button>
        <button
          type="button"
          onClick={() => {
            if (sessionActive) stopAllVoice();
            setVoiceModeType('turn');
          }}
          className={`min-h-[36px] rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
            voiceModeType === 'turn' ? 'bg-emerald-500 text-[#031009]' : 'text-emerald-200'
          }`}
        >
          Turn-Based TTS
        </button>
      </div>

      {/* Center Stonic Orb + Viewfinder-Free Real Camera + Transcript */}
      <div className="flex-1 flex flex-col items-center justify-center gap-2.5 my-2 overflow-y-auto">
        {/* Unclipped off-visual real <video> keeps hardware frames decoding with zero preview shown on screen */}
        <video
          ref={visionVideoRef}
          autoPlay
          playsInline
          muted
          className="pointer-events-none opacity-0 fixed bottom-0 right-0 w-16 h-16 -z-10"
        />

        <StonicOrb
          state={orbState}
          size="md"
          audioLevel={audioLevel}
          voiceGender={preferences.voiceGender === 'male' ? 'male' : 'female'}
          onChangeVoiceGender={(g) => {
            onChangeAiVoice(g === 'male' ? 'Charon' : 'Kore');
            if (sessionActive) stopAllVoice();
          }}
          showGenderToggle
          showTerminate={sessionActive || orbState === 'thinking' || orbState === 'speaking'}
          onTerminate={stopAllVoice}
          activeModuleLabel={voiceModeType === 'live' ? 'Live Duplex' : 'Voice'}
        />

        {visionActive ? (
          <div className="w-full max-w-sm rounded-2xl bg-[#07110C] border border-emerald-400/35 px-3 py-2 flex items-center justify-between gap-2 shadow-lg shrink-0">
            <div className="min-w-0">
              <div className="flex items-center gap-1.5 text-[11px] text-emerald-300 font-medium">
                <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse shrink-0" />
                <span className="truncate">
                  Real Vision Active (Screen Hidden){cameraResolution ? ` · ${cameraResolution}` : ''}
                  {framesSent > 0 ? ` · ${framesSent}f` : ''}
                </span>
              </div>
              <div className="text-[10px] text-emerald-400/75">
                Camera video hidden · Silence check-ins ON
              </div>
            </div>

            <div className="flex items-center gap-1 shrink-0">
              <button
                type="button"
                disabled={visionCheckingNow}
                onClick={() => void lookAtCameraNow()}
                className="px-2.5 py-1.5 rounded-lg bg-emerald-500 text-[#031009] text-[11px] font-semibold cursor-pointer disabled:opacity-60"
              >
                {visionCheckingNow ? 'Seeing…' : 'Look'}
              </button>
              <button
                type="button"
                onClick={() => {
                  const next = cameraFacing === 'user' ? 'environment' : 'user';
                  setCameraFacing(next);
                  void startVisionPresence(next);
                }}
                aria-label="Switch Front or Rear Camera"
                className="p-1.5 rounded-lg text-emerald-300 hover:bg-emerald-500/15 cursor-pointer"
              >
                <SwitchCamera className="w-3.5 h-3.5" />
              </button>
              <button
                type="button"
                onClick={stopVisionPresence}
                aria-label="Stop Camera"
                className="p-1.5 rounded-lg text-rose-300 hover:bg-rose-500/15 cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
        ) : (
          <button
            type="button"
            onClick={() => void startVisionPresence()}
            className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#0B1510] border border-emerald-500/30 text-xs text-emerald-200 hover:border-emerald-400/50 cursor-pointer"
          >
            <Camera className="w-3.5 h-3.5 text-emerald-400" />
            <span>Enable Background Camera (Screen Hidden)</span>
          </button>
        )}

        {connecting && (
          <div className="text-xs text-emerald-300">Connecting live voice channel…</div>
        )}

        {sessionActive && (
          <div className="text-[11px] font-medium text-emerald-300/90 text-center">
            {orbState === 'speaking'
              ? 'JUNAID AI is speaking — speak anytime to interrupt'
              : 'Ji Boss, main sun raha hoon — boliye'}
          </div>
        )}

        {userTranscript && (
          <div className="w-full max-w-sm bg-[#0B1510]/90 border border-emerald-500/20 rounded-2xl px-3.5 py-2.5 text-xs text-emerald-100">
            <div className="text-[10px] text-emerald-400/80 mb-0.5">Boss</div>
            <p className="leading-relaxed">{userTranscript}</p>
          </div>
        )}

        {aiTranscript && (
          <div className="w-full max-w-sm bg-[#07110C] border border-emerald-400/25 rounded-2xl px-3.5 py-2.5 text-xs text-emerald-50 max-h-32 overflow-y-auto">
            <div className="text-[10px] text-emerald-400 mb-0.5">
              JUNAID AI ({preferences.voiceGender === 'male' ? 'Male' : 'Female'})
            </div>
            <p className="leading-relaxed whitespace-pre-wrap">{aiTranscript}</p>
          </div>
        )}

        {errorMsg && (
          <div className="w-full max-w-sm bg-rose-950/60 border border-rose-500/35 rounded-xl px-3 py-2 text-xs text-rose-200">
            {errorMsg}
          </div>
        )}
      </div>

      {/* Bottom Controls: Live Call Start/Stop + Text-to-Voice Prompt */}
      <div className="space-y-2.5 shrink-0">
        <button
          type="button"
          onClick={toggleVoiceSession}
          disabled={connecting}
          className={`w-full min-h-[50px] rounded-2xl font-display font-semibold text-sm tracking-wide flex items-center justify-center gap-2.5 transition-all cursor-pointer ${
            sessionActive
              ? 'bg-emerald-500 text-[#031009] shadow-[0_0_24px_rgba(16,185,129,0.45)]'
              : 'bg-[#0E2017] hover:bg-[#132B1F] border border-emerald-500/40 text-emerald-100'
          }`}
        >
          {sessionActive ? <MicOff className="w-5 h-5" /> : <Mic className="w-5 h-5" />}
          <span>
            {connecting
              ? 'Connecting…'
              : sessionActive
              ? 'End Two-Way Voice'
              : voiceModeType === 'live'
              ? 'Start Live 2-Way Voice'
              : 'Tap to Speak (Auto Loop)'}
          </span>
        </button>

        <form onSubmit={sendLivePromptOrSpeak} className="flex gap-2">
          <input
            type="text"
            value={quickText}
            onChange={(e) => setQuickText(e.target.value)}
            placeholder="Ji Boss, type karein aur voice me sunein..."
            className="flex-1 min-h-[42px] bg-[#0B1510] border border-emerald-500/20 rounded-xl px-3 text-xs text-emerald-50 placeholder:text-emerald-500/50 focus:outline-none focus:border-emerald-400"
          />
          <button
            type="submit"
            disabled={!quickText.trim()}
            aria-label="Send to AI Voice"
            className="min-h-[42px] min-w-[42px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 disabled:text-emerald-700 text-[#031009] flex items-center justify-center cursor-pointer"
          >
            <Send className="w-4 h-4" />
          </button>
        </form>
      </div>
    </div>
  );
}
