import { useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Box,
  GitBranch,
  Loader2,
  Pause,
  Play,
  RotateCcw,
  Sparkles,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import type { DiagramNode, Generated3DModel, GeneratedDiagram } from '../types';

interface DiagramWorkshopViewProps {
  onBackHome: () => void;
}

const PRESETS_2D = [
  'AI Assistant Memory & Voice Flow',
  'How an Android App Connects to Gemini',
  'Solar Power Home System Mind Map',
  'E-Commerce Order Processing Pipeline',
];

const PRESETS_3D = [
  'Exploded AI Neural Architecture Layers',
  '3D Humanoid Companion Blueprint',
  'Smartphone Hardware Stack',
  'Electric Car Battery Pack Layers',
];

const GROUP_COLORS: Record<string, string> = {
  core: '#10b981',
  input: '#22d3ee',
  process: '#38bdf8',
  storage: '#2dd4bf',
  output: '#6ee7b7',
};

export function DiagramWorkshopView({ onBackHome }: DiagramWorkshopViewProps) {
  const [tab, setTab] = useState<'diagram' | '3d'>('diagram');
  const [prompt, setPrompt] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const [diagram, setDiagram] = useState<GeneratedDiagram | null>(null);
  const [selectedNode, setSelectedNode] = useState<DiagramNode | null>(null);
  const [zoom2d, setZoom2d] = useState(1);

  const [model3d, setModel3d] = useState<Generated3DModel | null>(null);
  const [explode, setExplode] = useState(0.65);
  const [autoSpin, setAutoSpin] = useState(true);
  const [zoom3d, setZoom3d] = useState(1);
  const [selectedLayerIdx, setSelectedLayerIdx] = useState<number>(0);

  const rotRef = useRef({ yaw: 0.62, pitch: 0.42 });
  const dragRef = useRef<{ active: boolean; x: number; y: number }>({ active: false, x: 0, y: 0 });
  const canvas3dRef = useRef<HTMLCanvasElement | null>(null);

  const generate = async (targetPrompt?: string, targetMode?: 'diagram' | '3d') => {
    const activeMode = targetMode ?? tab;
    const text = (targetPrompt ?? prompt).trim();
    if (!text) {
      setError('Enter an idea or tap a preset above.');
      return;
    }
    setLoading(true);
    setError('');
    try {
      const resp = await fetch('/api/diagrams/generate', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ prompt: text, mode: activeMode }),
      });
      const json = await resp.json();
      if (!resp.ok) {
        throw new Error(json?.message || 'Failed to generate diagram.');
      }
      if (activeMode === '3d') {
        const m = json.data as Generated3DModel;
        if (!Array.isArray(m?.layers) || m.layers.length === 0) {
          throw new Error('Could not build 3D layers from that idea. Try being more specific.');
        }
        setModel3d(m);
        setSelectedLayerIdx(0);
        setTab('3d');
      } else {
        const d = json.data as GeneratedDiagram;
        if (!Array.isArray(d?.nodes) || d.nodes.length === 0) {
          throw new Error('Could not build nodes from that idea. Try being more specific.');
        }
        setDiagram(d);
        setSelectedNode(d.nodes[0] ?? null);
        setZoom2d(1);
        setTab('diagram');
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Network error generating diagram.');
    } finally {
      setLoading(false);
    }
  };

  // Interactive 60fps 3D isometric holographic exploded-layer renderer
  useEffect(() => {
    if (tab !== '3d' || !model3d) return;
    const canvas = canvas3dRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = 360;
    const h = 290;
    canvas.width = w * dpr;
    canvas.height = h * dpr;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const project = (x: number, y: number, z: number) => {
      const { yaw, pitch } = rotRef.current;
      const cosY = Math.cos(yaw);
      const sinY = Math.sin(yaw);
      const cosP = Math.cos(pitch);
      const sinP = Math.sin(pitch);

      const x1 = x * cosY - z * sinY;
      const z1 = x * sinY + z * cosY;
      const y2 = y * cosP - z1 * sinP;
      const z2 = y * sinP + z1 * cosP;

      const fov = 420 * zoom3d;
      const dist = fov / (fov + z2 + 260);
      return {
        sx: w / 2 + x1 * dist,
        sy: h / 2 + y2 * dist,
        depth: z2,
      };
    };

    let raf = 0;
    let last = performance.now();

    const draw = (now: number) => {
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      if (autoSpin && !dragRef.current.active) {
        rotRef.current.yaw += dt * 0.42;
      }

      ctx.clearRect(0, 0, w, h);

      // Subtle holographic grid floor glow
      const bg = ctx.createRadialGradient(w / 2, h / 2, 10, w / 2, h / 2, 165);
      bg.addColorStop(0, 'rgba(16, 185, 129, 0.14)');
      bg.addColorStop(0.55, 'rgba(34, 211, 238, 0.05)');
      bg.addColorStop(1, 'rgba(4, 8, 6, 0)');
      ctx.fillStyle = bg;
      ctx.fillRect(0, 0, w, h);

      const layers = model3d.layers;
      const count = layers.length;
      const spacing = 22 + explode * 36;
      const startY = -((count - 1) * spacing) / 2;

      // Vertical spine connector beams linking all exploded layers
      ctx.strokeStyle = 'rgba(56, 189, 248, 0.25)';
      ctx.lineWidth = 1;
      ctx.setLineDash([3, 4]);
      for (const [cx, cz] of [
        [-64, -44],
        [64, -44],
        [64, 44],
        [-64, 44],
      ]) {
        const pTop = project(cx, startY, cz);
        const pBot = project(cx, startY + (count - 1) * spacing, cz);
        ctx.beginPath();
        ctx.moveTo(pTop.sx, pTop.sy);
        ctx.lineTo(pBot.sx, pBot.sy);
        ctx.stroke();
      }
      ctx.setLineDash([]);

      // Draw layers bottom-to-top so front layers cleanly overlap
      const order = layers.map((layer, idx) => ({
        layer,
        idx,
        y: startY + idx * spacing,
        depth: project(0, startY + idx * spacing, 0).depth,
      }));
      order.sort((a, b) => b.depth - a.depth);

      for (const entry of order) {
        const { layer, idx, y } = entry;
        const isSel = idx === selectedLayerIdx;
        const hex = layer.color || '#22d3ee';
        const hw = 74;
        const hd = 52;

        if (layer.shape === 'ring') {
          ctx.beginPath();
          for (let i = 0; i <= 36; i++) {
            const a = (i / 36) * Math.PI * 2;
            const p = project(Math.cos(a) * hw * 0.9, y, Math.sin(a) * hd * 0.98);
            if (i === 0) ctx.moveTo(p.sx, p.sy);
            else ctx.lineTo(p.sx, p.sy);
          }
          ctx.fillStyle = isSel ? `${hex}38` : `${hex}1A`;
          ctx.fill();
          ctx.strokeStyle = isSel ? '#ecfeff' : hex;
          ctx.lineWidth = isSel ? 2.2 : 1.3;
          ctx.stroke();
        } else if (layer.shape === 'core') {
          const center = project(0, y, 0);
          const rad = (isSel ? 34 : 28) * zoom3d;
          const cg = ctx.createRadialGradient(center.sx, center.sy, 2, center.sx, center.sy, rad);
          cg.addColorStop(0, '#ecfeff');
          cg.addColorStop(0.45, `${hex}B8`);
          cg.addColorStop(1, `${hex}00`);
          ctx.fillStyle = cg;
          ctx.beginPath();
          ctx.arc(center.sx, center.sy, rad, 0, Math.PI * 2);
          ctx.fill();
          // Orbit ring around core
          ctx.beginPath();
          for (let i = 0; i <= 28; i++) {
            const a = (i / 28) * Math.PI * 2;
            const p = project(Math.cos(a) * 44, y, Math.sin(a) * 44);
            if (i === 0) ctx.moveTo(p.sx, p.sy);
            else ctx.lineTo(p.sx, p.sy);
          }
          ctx.strokeStyle = isSel ? '#ffffff' : hex;
          ctx.lineWidth = 1.4;
          ctx.stroke();
        } else {
          // Isometric glass plate / grid / nodes layer
          const c0 = project(-hw, y, -hd);
          const c1 = project(hw, y, -hd);
          const c2 = project(hw, y, hd);
          const c3 = project(-hw, y, hd);

          ctx.beginPath();
          ctx.moveTo(c0.sx, c0.sy);
          ctx.lineTo(c1.sx, c1.sy);
          ctx.lineTo(c2.sx, c2.sy);
          ctx.lineTo(c3.sx, c3.sy);
          ctx.closePath();
          ctx.fillStyle = isSel ? `${hex}44` : `${hex}22`;
          ctx.fill();
          ctx.strokeStyle = isSel ? '#ecfeff' : hex;
          ctx.lineWidth = isSel ? 2.2 : 1.3;
          ctx.stroke();

          if (layer.shape === 'grid') {
            ctx.strokeStyle = `${hex}55`;
            ctx.lineWidth = 0.8;
            for (const f of [-0.5, 0, 0.5]) {
              const a = project(hw * f, y, -hd);
              const b = project(hw * f, y, hd);
              ctx.beginPath();
              ctx.moveTo(a.sx, a.sy);
              ctx.lineTo(b.sx, b.sy);
              ctx.stroke();
              const d = project(-hw, y, hd * f);
              const e = project(hw, y, hd * f);
              ctx.beginPath();
              ctx.moveTo(d.sx, d.sy);
              ctx.lineTo(e.sx, e.sy);
              ctx.stroke();
            }
          }

          if (layer.shape === 'nodes') {
            for (const [nx, nz] of [
              [-36, -20],
              [0, 0],
              [36, -18],
              [-28, 22],
              [30, 20],
            ]) {
              const np = project(nx, y, nz);
              ctx.fillStyle = '#ecfeff';
              ctx.beginPath();
              ctx.arc(np.sx, np.sy, isSel ? 4.2 : 3.2, 0, Math.PI * 2);
              ctx.fill();
            }
          }
        }

        // Layer index label off to the right edge
        const labelPt = project(hw + 14, y, 0);
        ctx.fillStyle = isSel ? '#ecfeff' : 'rgba(207,250,254,0.72)';
        ctx.font = `${isSel ? 'bold ' : ''}10px ui-monospace, monospace`;
        ctx.fillText(`L${idx + 1}`, labelPt.sx, labelPt.sy + 3);
      }

      raf = requestAnimationFrame(draw);
    };

    raf = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(raf);
  }, [tab, model3d, explode, autoSpin, zoom3d, selectedLayerIdx]);

  const activePresets = tab === '3d' ? PRESETS_3D : PRESETS_2D;

  return (
    <div className="flex flex-col h-full bg-[#040806] text-emerald-50">
      {/* Header */}
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A] shrink-0">
        <button
          type="button"
          onClick={onBackHome}
          className="min-h-[40px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>
        <div className="font-display text-sm font-semibold text-emerald-50">
          Diagrams &amp; 3D Workshop
        </div>
        <div className="w-12" />
      </div>

      {/* Mode Switch Tabs */}
      <div className="px-4 pt-3 pb-2 shrink-0">
        <div className="grid grid-cols-2 p-1 rounded-full bg-[#081310] border border-emerald-500/30">
          <button
            type="button"
            onClick={() => setTab('diagram')}
            className={`min-h-[38px] rounded-full text-xs font-bold flex items-center justify-center gap-1.5 transition-all cursor-pointer ${
              tab === 'diagram'
                ? 'bg-gradient-to-b from-emerald-400 to-emerald-600 text-[#031009] shadow-[0_0_16px_rgba(16,185,129,0.5)]'
                : 'text-emerald-200/70 hover:text-emerald-100'
            }`}
          >
            <GitBranch className="w-3.5 h-3.5" />
            <span>2D Diagrams</span>
          </button>
          <button
            type="button"
            onClick={() => setTab('3d')}
            className={`min-h-[38px] rounded-full text-xs font-bold flex items-center justify-center gap-1.5 transition-all cursor-pointer ${
              tab === '3d'
                ? 'bg-gradient-to-b from-emerald-400 to-emerald-600 text-[#031009] shadow-[0_0_16px_rgba(16,185,129,0.5)]'
                : 'text-emerald-200/70 hover:text-emerald-100'
            }`}
          >
            <Box className="w-3.5 h-3.5" />
            <span>3D Workshop</span>
          </button>
        </div>
      </div>

      <div className="flex-1 overflow-y-auto px-4 pb-6 space-y-3">
        {/* Prompt Input */}
        <div className="p-3 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2.5">
          <div className="flex gap-2">
            <input
              type="text"
              value={prompt}
              onChange={(e) => setPrompt(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && !loading) void generate();
              }}
              placeholder={
                tab === '3d'
                  ? 'Describe a 3D exploded model…'
                  : 'Describe an idea to turn into a diagram…'
              }
              className="flex-1 min-h-[42px] bg-[#040907] border border-emerald-500/25 rounded-xl px-3 text-xs text-emerald-50 placeholder:text-emerald-300/40 focus:outline-none focus:border-emerald-400"
            />
            <button
              type="button"
              disabled={loading}
              onClick={() => void generate()}
              className="min-h-[42px] px-4 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-[#031009] text-xs font-bold flex items-center gap-1.5 shrink-0 cursor-pointer disabled:opacity-60"
            >
              {loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Sparkles className="w-3.5 h-3.5" />}
              <span>{loading ? 'Building' : 'Build'}</span>
            </button>
          </div>

          <div className="flex flex-wrap gap-1.5">
            {activePresets.map((p) => (
              <button
                key={p}
                type="button"
                onClick={() => {
                  setPrompt(p);
                  void generate(p, tab);
                }}
                className="px-2.5 py-1 rounded-full bg-[#06100C] border border-emerald-500/25 text-[10px] text-emerald-200/85 hover:border-emerald-400/60 cursor-pointer"
              >
                {p}
              </button>
            ))}
          </div>
        </div>

        {error && (
          <div className="p-3 rounded-xl bg-rose-950/60 border border-rose-500/40 text-xs text-rose-200">
            {error}
          </div>
        )}

        {/* 2D Diagram View */}
        {tab === 'diagram' && (
          <div className="rounded-2xl bg-[#050C0B] border border-emerald-500/20 overflow-hidden">
            {diagram ? (
              <>
                <div className="px-3.5 py-2.5 border-b border-emerald-500/15 flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-xs font-bold text-emerald-50 truncate">{diagram.title}</div>
                    <div className="text-[11px] text-cyan-200/75 line-clamp-2">{diagram.summary}</div>
                  </div>
                  <div className="flex items-center gap-1 shrink-0">
                    <button
                      type="button"
                      onClick={() => setZoom2d((z) => Math.max(0.75, z - 0.15))}
                      className="p-1.5 rounded-lg bg-[#0B1510] text-emerald-300 cursor-pointer"
                      aria-label="Zoom out"
                    >
                      <ZoomOut className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => setZoom2d((z) => Math.min(1.6, z + 0.15))}
                      className="p-1.5 rounded-lg bg-[#0B1510] text-emerald-300 cursor-pointer"
                      aria-label="Zoom in"
                    >
                      <ZoomIn className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                <div className="overflow-auto p-2">
                  <svg
                    viewBox="0 0 600 420"
                    className="w-full h-[280px] select-none transition-transform"
                    style={{ transform: `scale(${zoom2d})`, transformOrigin: 'center center' }}
                  >
                    <defs>
                      <radialGradient id="diagGlow" cx="50%" cy="50%" r="50%">
                        <stop offset="0%" stopColor="rgba(16,185,129,0.16)" />
                        <stop offset="100%" stopColor="rgba(4,8,6,0)" />
                      </radialGradient>
                    </defs>
                    <rect width="600" height="420" fill="url(#diagGlow)" />

                    {/* Curved glowing edges */}
                    {diagram.edges.map((edge, idx) => {
                      const a = diagram.nodes.find((n) => n.id === edge.from);
                      const b = diagram.nodes.find((n) => n.id === edge.to);
                      if (!a || !b) return null;
                      const x1 = a.x * 540 + 30;
                      const y1 = a.y * 350 + 35;
                      const x2 = b.x * 540 + 30;
                      const y2 = b.y * 350 + 35;
                      const mx = (x1 + x2) / 2;
                      const my = (y1 + y2) / 2 - 14;
                      return (
                        <g key={`${edge.from}-${edge.to}-${idx}`}>
                          <path
                            d={`M ${x1} ${y1} Q ${mx} ${my} ${x2} ${y2}`}
                            fill="none"
                            stroke="rgba(56, 189, 248, 0.55)"
                            strokeWidth="2"
                          />
                          {edge.label && (
                            <text
                              x={mx}
                              y={my}
                              textAnchor="middle"
                              fill="rgba(186, 230, 253, 0.8)"
                              fontSize="9"
                            >
                              {edge.label}
                            </text>
                          )}
                        </g>
                      );
                    })}

                    {/* Interactive nodes */}
                    {diagram.nodes.map((node) => {
                      const nx = node.x * 540 + 30;
                      const ny = node.y * 350 + 35;
                      const active = selectedNode?.id === node.id;
                      const color = GROUP_COLORS[node.group] || '#22d3ee';
                      const boxW = Math.min(136, Math.max(82, node.label.length * 7.2 + 20));
                      return (
                        <g
                          key={node.id}
                          onClick={() => setSelectedNode(node)}
                          className="cursor-pointer"
                        >
                          <rect
                            x={nx - boxW / 2}
                            y={ny - 18}
                            width={boxW}
                            height="36"
                            rx="10"
                            fill={active ? '#0e2c24' : '#081512'}
                            stroke={active ? '#a7f3d0' : color}
                            strokeWidth={active ? 2.4 : 1.4}
                          />
                          <text
                            x={nx}
                            y={ny + 4}
                            textAnchor="middle"
                            fill="#ecfeff"
                            fontSize="11"
                            fontWeight={active ? 700 : 500}
                          >
                            {node.label.slice(0, 20)}
                          </text>
                        </g>
                      );
                    })}
                  </svg>
                </div>

                {selectedNode && (
                  <div className="px-3.5 py-2.5 border-t border-emerald-500/15 bg-[#081310] text-xs">
                    <div className="font-bold text-emerald-300">{selectedNode.label}</div>
                    <p className="text-emerald-100/80 mt-0.5 leading-relaxed">
                      {selectedNode.description}
                    </p>
                  </div>
                )}
              </>
            ) : (
              <div className="p-8 text-center text-xs text-emerald-200/65 space-y-1.5">
                <GitBranch className="w-7 h-7 mx-auto text-emerald-400/70" />
                <div className="font-semibold text-emerald-100">Turn Ideas into Diagrams</div>
                <p>Type any concept above or tap a preset to generate an interactive mind map.</p>
              </div>
            )}
          </div>
        )}

        {/* 3D Workshop View */}
        {tab === '3d' && (
          <div className="rounded-2xl bg-[#050C0B] border border-emerald-500/20 overflow-hidden">
            {model3d ? (
              <>
                <div className="px-3.5 py-2.5 border-b border-emerald-500/15 flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-xs font-bold text-emerald-50 truncate">{model3d.title}</div>
                    <div className="text-[11px] text-cyan-200/75 line-clamp-2">{model3d.summary}</div>
                  </div>
                  <div className="flex items-center gap-1 shrink-0">
                    <button
                      type="button"
                      onClick={() => setAutoSpin((s) => !s)}
                      className="p-1.5 rounded-lg bg-[#0B1510] text-emerald-300 cursor-pointer"
                      aria-label="Toggle auto rotate"
                    >
                      {autoSpin ? <Pause className="w-3.5 h-3.5" /> : <Play className="w-3.5 h-3.5" />}
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        rotRef.current = { yaw: 0.62, pitch: 0.42 };
                        setZoom3d(1);
                      }}
                      className="p-1.5 rounded-lg bg-[#0B1510] text-emerald-300 cursor-pointer"
                      aria-label="Reset camera"
                    >
                      <RotateCcw className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                <div className="flex justify-center bg-[#040908] touch-none">
                  <canvas
                    ref={canvas3dRef}
                    style={{ width: 360, height: 290 }}
                    className="max-w-full cursor-grab active:cursor-grabbing"
                    onPointerDown={(e) => {
                      dragRef.current = { active: true, x: e.clientX, y: e.clientY };
                    }}
                    onPointerMove={(e) => {
                      if (!dragRef.current.active) return;
                      const dx = e.clientX - dragRef.current.x;
                      const dy = e.clientY - dragRef.current.y;
                      dragRef.current.x = e.clientX;
                      dragRef.current.y = e.clientY;
                      rotRef.current.yaw += dx * 0.01;
                      rotRef.current.pitch = Math.max(-1.0, Math.min(1.25, rotRef.current.pitch + dy * 0.01));
                    }}
                    onPointerUp={() => {
                      dragRef.current.active = false;
                    }}
                    onPointerLeave={() => {
                      dragRef.current.active = false;
                    }}
                  />
                </div>

                <div className="px-3.5 py-2.5 border-t border-emerald-500/15 space-y-2 bg-[#071210]">
                  <div className="flex items-center justify-between text-[11px] text-emerald-200/80">
                    <span>Explode Layers (drag canvas to rotate)</span>
                    <span className="font-mono-tabular text-emerald-300">
                      {Math.round(explode * 100)}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min="0"
                    max="1"
                    step="0.05"
                    value={explode}
                    onChange={(e) => setExplode(Number(e.target.value))}
                    className="w-full accent-emerald-400"
                  />

                  <div className="grid grid-cols-1 gap-1.5 pt-1">
                    {model3d.layers.map((layer, idx) => (
                      <button
                        key={`${layer.name}-${idx}`}
                        type="button"
                        onClick={() => setSelectedLayerIdx(idx)}
                        className={`text-left px-3 py-2 rounded-xl border transition-colors cursor-pointer ${
                          selectedLayerIdx === idx
                            ? 'bg-emerald-950/70 border-emerald-400/70'
                            : 'bg-[#050B09] border-emerald-500/15 hover:border-emerald-500/40'
                        }`}
                      >
                        <div className="flex items-center justify-between text-xs font-semibold">
                          <span className="text-emerald-50">
                            L{idx + 1} · {layer.name}
                          </span>
                          <span className="text-[10px] text-cyan-300">{layer.shape}</span>
                        </div>
                        <div className="text-[11px] text-emerald-200/75">{layer.subtitle}</div>
                        {layer.items?.length > 0 && (
                          <div className="text-[10px] text-cyan-200/70 mt-1">
                            {layer.items.join(' · ')}
                          </div>
                        )}
                      </button>
                    ))}
                  </div>
                </div>
              </>
            ) : (
              <div className="p-8 text-center text-xs text-emerald-200/65 space-y-1.5">
                <Box className="w-7 h-7 mx-auto text-emerald-400/70" />
                <div className="font-semibold text-emerald-100">Interactive 3D Diagram Workshop</div>
                <p>Describe any system or tap a preset above to build a rotatable 3D exploded model.</p>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
