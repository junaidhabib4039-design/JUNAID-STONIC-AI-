import { ArrowLeft, CheckCircle2, Circle, ListChecks, Sparkles, Square, Trash2 } from 'lucide-react';
import type { ProductivityItem, ReminderItem, TaskPlan } from '../types';

interface ProductivityRemindersViewProps {
  reminders: ReminderItem[];
  productivity: ProductivityItem[];
  plans?: TaskPlan[];
  proactiveMessage: string | null;
  proactiveLoading: boolean;
  onToggleReminder: (id: string) => void;
  onDeleteReminder: (id: string) => void;
  onToggleProductivity: (id: string) => void;
  onDeleteProductivity: (id: string) => void;
  onCancelPlan?: (id: string) => void;
  onRunProactiveCheck: () => void;
  onBackHome: () => void;
}

export function ProductivityRemindersView({
  reminders,
  productivity,
  plans = [],
  proactiveMessage,
  proactiveLoading,
  onToggleReminder,
  onDeleteReminder,
  onToggleProductivity,
  onDeleteProductivity,
  onCancelPlan,
  onRunProactiveCheck,
  onBackHome,
}: ProductivityRemindersViewProps) {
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

        <div className="font-display text-sm font-semibold text-emerald-50">AI Activity & Reminders</div>

        <button
          type="button"
          onClick={onRunProactiveCheck}
          disabled={proactiveLoading}
          className="min-h-[40px] px-3 rounded-xl bg-[#0B1510] border border-emerald-500/30 text-emerald-300 text-xs font-medium flex items-center gap-1.5 cursor-pointer"
        >
          <Sparkles className="w-3.5 h-3.5" />
          <span>{proactiveLoading ? 'Checking…' : 'Check-In'}</span>
        </button>
      </div>

      <div className="flex-1 overflow-y-auto p-4 space-y-5">
        <div className="p-3 rounded-xl bg-[#08120D] border border-emerald-500/15 text-xs text-emerald-300/85 leading-relaxed">
          Speak or type a command in Voice or Chat—JUNAID AI automatically creates reminders, tasks, and plans for you here.
        </div>

        {proactiveMessage && (
          <div className="p-3.5 rounded-2xl bg-[#0D1E16] border border-emerald-400/35 text-xs text-emerald-100 leading-relaxed">
            <div className="font-semibold text-emerald-300 mb-1">Warm Check-In</div>
            {proactiveMessage}
          </div>
        )}

        {/* AI-Scheduled Reminders */}
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-sm font-semibold text-emerald-100">Reminders</h2>
            <span className="text-xs text-emerald-400/75 font-mono-tabular">{reminders.length}</span>
          </div>

          {reminders.length === 0 ? (
            <p className="text-xs text-emerald-400/65 py-2">
              No reminders yet. Say “Remind me in 5 minutes to drink water.”
            </p>
          ) : (
            <div className="space-y-2">
              {reminders.map((r) => (
                <div
                  key={r.id}
                  className="flex items-center justify-between gap-2 p-3 rounded-xl bg-[#0B1510] border border-emerald-500/15"
                >
                  <button
                    type="button"
                    onClick={() => onToggleReminder(r.id)}
                    className="flex items-center gap-2.5 text-left min-w-0 flex-1 cursor-pointer"
                  >
                    {r.completed ? (
                      <CheckCircle2 className="w-5 h-5 text-emerald-400 shrink-0" />
                    ) : (
                      <Circle className="w-5 h-5 text-emerald-500/50 shrink-0" />
                    )}
                    <div className="min-w-0">
                      <div className={`text-xs font-medium truncate ${r.completed ? 'line-through text-emerald-500/60' : 'text-emerald-100'}`}>
                        {r.title}
                      </div>
                      <div className="text-[11px] text-emerald-400/75 font-mono-tabular">
                        Due {new Date(r.dueAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
                      </div>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeleteReminder(r.id)}
                    aria-label="Delete Reminder"
                    className="min-h-[36px] min-w-[36px] text-rose-300/80 hover:text-rose-200 flex items-center justify-center cursor-pointer"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* AI-Added Notes & To-Dos */}
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-sm font-semibold text-emerald-100">Notes & Tasks</h2>
            <span className="text-xs text-emerald-400/75 font-mono-tabular">{productivity.length}</span>
          </div>

          {productivity.length === 0 ? (
            <p className="text-xs text-emerald-400/65 py-2">
              No tasks added yet. Tell JUNAID AI to note or track anything for you.
            </p>
          ) : (
            <div className="space-y-2">
              {productivity.map((p) => (
                <div
                  key={p.id}
                  className="flex items-center justify-between gap-2 p-3 rounded-xl bg-[#0B1510] border border-emerald-500/15"
                >
                  <button
                    type="button"
                    onClick={() => onToggleProductivity(p.id)}
                    className="flex items-center gap-2.5 text-left min-w-0 flex-1 cursor-pointer"
                  >
                    {p.done ? (
                      <CheckCircle2 className="w-5 h-5 text-emerald-400 shrink-0" />
                    ) : (
                      <Circle className="w-5 h-5 text-emerald-500/50 shrink-0" />
                    )}
                    <div className="min-w-0">
                      <div className={`text-xs font-medium truncate ${p.done ? 'line-through text-emerald-500/60' : 'text-emerald-100'}`}>
                        {p.title}
                      </div>
                      <div className="text-[11px] text-emerald-400/75 capitalize">{p.kind}</div>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeleteProductivity(p.id)}
                    aria-label="Delete Item"
                    className="min-h-[36px] min-w-[36px] text-rose-300/80 hover:text-rose-200 flex items-center justify-center cursor-pointer"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* Autonomous AI Task Plans */}
        {plans.length > 0 && (
          <section className="space-y-2.5">
            <div className="flex items-center justify-between">
              <h2 className="font-display text-sm font-semibold text-emerald-100 flex items-center gap-1.5">
                <ListChecks className="w-4 h-4 text-emerald-400" />
                <span>Autonomous Task Plans</span>
              </h2>
              <span className="text-xs text-emerald-400/75 font-mono-tabular">{plans.length}</span>
            </div>

            <div className="space-y-2.5">
              {plans.map((plan) => (
                <div
                  key={plan.id}
                  className="p-3.5 rounded-2xl bg-[#0B1510] border border-emerald-500/20 space-y-2"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <div className="text-xs font-semibold text-emerald-100">{plan.goal}</div>
                      <div className="text-[11px] text-emerald-400/80 capitalize">
                        {plan.status} · {plan.steps.length} steps
                      </div>
                    </div>
                    {onCancelPlan && plan.status !== 'completed' && plan.status !== 'cancelled' && (
                      <button
                        type="button"
                        onClick={() => onCancelPlan(plan.id)}
                        className="min-h-[32px] px-2.5 rounded-lg bg-rose-950/70 border border-rose-500/40 text-rose-100 text-[11px] flex items-center gap-1 cursor-pointer"
                      >
                        <Square className="w-3 h-3" />
                        <span>Stop</span>
                      </button>
                    )}
                  </div>
                  <ol className="space-y-1">
                    {plan.steps.map((st, idx) => (
                      <li key={`${plan.id}-${idx}`} className="flex items-start gap-2 text-xs text-emerald-100/85">
                        <CheckCircle2
                          className={`w-3.5 h-3.5 mt-0.5 shrink-0 ${
                            st.status === 'done'
                              ? 'text-emerald-400'
                              : st.status === 'running'
                              ? 'text-amber-300'
                              : st.status === 'cancelled'
                              ? 'text-rose-400'
                              : 'text-emerald-700'
                          }`}
                        />
                        <span>{st.label}</span>
                      </li>
                    ))}
                  </ol>
                </div>
              ))}
            </div>
          </section>
        )}
      </div>
    </div>
  );
}
