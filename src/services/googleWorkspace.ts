import { invalidateGoogleAccessToken } from './googleAuth';

export class WorkspaceAuthError extends Error {
  status: number;
  constructor(message: string, status = 401) {
    super(message);
    this.name = 'WorkspaceAuthError';
    this.status = status;
  }
}

export interface DriveFileSummary {
  id: string;
  name: string;
  mimeType: string;
  modifiedTime?: string;
  webViewLink?: string;
  size?: string;
}

export interface GmailMessageSummary {
  id: string;
  threadId: string;
  subject: string;
  from: string;
  date: string;
  snippet: string;
}

export interface CalendarEventSummary {
  id: string;
  summary: string;
  start: string;
  end: string;
  location?: string;
  htmlLink?: string;
}

export interface GoogleTaskListSummary {
  id: string;
  title: string;
}

export interface GoogleTaskSummary {
  id: string;
  listId: string;
  title: string;
  notes?: string;
  due?: string;
  status: 'needsAction' | 'completed';
}

export interface ContactSummary {
  resourceName: string;
  name: string;
  email?: string;
  phone?: string;
}

async function wsFetch<T>(url: string, token: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    ...init,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
      ...(init?.headers ?? {}),
    },
  });

  if (res.status === 401) {
    invalidateGoogleAccessToken();
    throw new WorkspaceAuthError('Google session expired. Please sign in with Google again.', 401);
  }

  if (!res.ok) {
    const errBody = await res.text().catch(() => '');
    throw new Error(`Google API error (${res.status}): ${errBody || res.statusText}`);
  }

  if (res.status === 204) {
    return {} as T;
  }
  return (await res.json()) as T;
}

// 1. User Profile (People API)
export async function fetchGoogleProfile(token: string): Promise<{ name: string; email: string }> {
  const data = await wsFetch<{
    names?: Array<{ displayName?: string }>;
    emailAddresses?: Array<{ value?: string }>;
  }>('https://people.googleapis.com/v1/people/me?personFields=names,emailAddresses', token);
  return {
    name: data.names?.[0]?.displayName || '',
    email: data.emailAddresses?.[0]?.value || '',
  };
}

// 2. Google Drive
export async function listDriveFiles(
  token: string,
  opts?: { mimeTypeFilter?: string; query?: string; pageSize?: number }
): Promise<DriveFileSummary[]> {
  const clauses = ['trashed = false'];
  if (opts?.mimeTypeFilter) {
    clauses.push(`mimeType = '${opts.mimeTypeFilter.replace(/'/g, "\\'")}'`);
  }
  if (opts?.query?.trim()) {
    clauses.push(`name contains '${opts.query.trim().replace(/'/g, "\\'")}'`);
  }
  const params = new URLSearchParams({
    pageSize: String(opts?.pageSize ?? 20),
    orderBy: 'modifiedTime desc',
    q: clauses.join(' and '),
    fields: 'files(id,name,mimeType,modifiedTime,webViewLink,size)',
  });
  const data = await wsFetch<{ files?: DriveFileSummary[] }>(
    `https://www.googleapis.com/drive/v3/files?${params.toString()}`,
    token
  );
  return data.files ?? [];
}

export async function deleteDriveFile(token: string, fileId: string): Promise<void> {
  const safeId = encodeURIComponent(fileId.trim());
  await wsFetch(`https://www.googleapis.com/drive/v3/files/${safeId}`, token, {
    method: 'DELETE',
  });
}

// 3. Gmail
export async function listGmailMessages(
  token: string,
  query?: string,
  maxResults = 10
): Promise<GmailMessageSummary[]> {
  const params = new URLSearchParams({ maxResults: String(maxResults) });
  if (query?.trim()) params.set('q', query.trim());
  const list = await wsFetch<{ messages?: Array<{ id: string; threadId: string }> }>(
    `https://gmail.googleapis.com/gmail/v1/users/me/messages?${params.toString()}`,
    token
  );
  const refs = list.messages ?? [];
  if (refs.length === 0) return [];

  const details = await Promise.all(
    refs.slice(0, maxResults).map(async (m) => {
      const msg = await wsFetch<{
        id: string;
        threadId: string;
        snippet?: string;
        payload?: { headers?: Array<{ name: string; value: string }> };
      }>(
        `https://gmail.googleapis.com/gmail/v1/users/me/messages/${encodeURIComponent(m.id)}?format=metadata&metadataHeaders=Subject&metadataHeaders=From&metadataHeaders=Date`,
        token
      );
      const headers = msg.payload?.headers ?? [];
      const getH = (n: string) => headers.find((h) => h.name.toLowerCase() === n)?.value || '';
      return {
        id: msg.id,
        threadId: msg.threadId,
        subject: getH('subject') || '(No subject)',
        from: getH('from') || 'Unknown sender',
        date: getH('date'),
        snippet: msg.snippet || '',
      };
    })
  );
  return details;
}

export async function sendGmailMessage(
  token: string,
  to: string,
  subject: string,
  body: string
): Promise<{ id: string }> {
  const cleanTo = to.replace(/[\r\n]/g, '').trim();
  const cleanSubject = subject.replace(/[\r\n]/g, '').trim();
  const mime = [
    `To: ${cleanTo}`,
    `Subject: ${cleanSubject}`,
    'Content-Type: text/plain; charset="UTF-8"',
    'MIME-Version: 1.0',
    '',
    body,
  ].join('\r\n');

  const bytes = new TextEncoder().encode(mime);
  let binary = '';
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  const raw = btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

  return wsFetch<{ id: string }>('https://gmail.googleapis.com/gmail/v1/users/me/messages/send', token, {
    method: 'POST',
    body: JSON.stringify({ raw }),
  });
}

// 4. Google Calendar
export async function listCalendarEvents(token: string, maxResults = 15): Promise<CalendarEventSummary[]> {
  const params = new URLSearchParams({
    timeMin: new Date().toISOString(),
    singleEvents: 'true',
    orderBy: 'startTime',
    maxResults: String(maxResults),
  });
  const data = await wsFetch<{
    items?: Array<{
      id: string;
      summary?: string;
      location?: string;
      htmlLink?: string;
      start?: { dateTime?: string; date?: string };
      end?: { dateTime?: string; date?: string };
    }>;
  }>(`https://www.googleapis.com/calendar/v3/calendars/primary/events?${params.toString()}`, token);

  return (data.items ?? []).map((ev) => ({
    id: ev.id,
    summary: ev.summary || '(Untitled event)',
    start: ev.start?.dateTime || ev.start?.date || '',
    end: ev.end?.dateTime || ev.end?.date || '',
    location: ev.location,
    htmlLink: ev.htmlLink,
  }));
}

export async function createCalendarEvent(
  token: string,
  params: { summary: string; startIso: string; endIso?: string; description?: string; location?: string }
): Promise<CalendarEventSummary> {
  const startMs = Date.parse(params.startIso);
  const resolvedStart = Number.isNaN(startMs) ? new Date(Date.now() + 3600_000).toISOString() : new Date(startMs).toISOString();
  const resolvedEnd =
    params.endIso && !Number.isNaN(Date.parse(params.endIso))
      ? new Date(Date.parse(params.endIso)).toISOString()
      : new Date(Date.parse(resolvedStart) + 3600_000).toISOString();

  const created = await wsFetch<{
    id: string;
    summary?: string;
    location?: string;
    htmlLink?: string;
    start?: { dateTime?: string };
    end?: { dateTime?: string };
  }>('https://www.googleapis.com/calendar/v3/calendars/primary/events', token, {
    method: 'POST',
    body: JSON.stringify({
      summary: params.summary,
      description: params.description || undefined,
      location: params.location || undefined,
      start: { dateTime: resolvedStart },
      end: { dateTime: resolvedEnd },
    }),
  });

  return {
    id: created.id,
    summary: created.summary || params.summary,
    start: created.start?.dateTime || resolvedStart,
    end: created.end?.dateTime || resolvedEnd,
    location: created.location,
    htmlLink: created.htmlLink,
  };
}

export async function deleteCalendarEvent(token: string, eventId: string): Promise<void> {
  const safeId = encodeURIComponent(eventId.trim());
  await wsFetch(`https://www.googleapis.com/calendar/v3/calendars/primary/events/${safeId}`, token, {
    method: 'DELETE',
  });
}

// 5. Google Docs / Sheets / Slides / Forms
export async function readGoogleDocText(token: string, documentId: string): Promise<{ title: string; text: string }> {
  const safeId = encodeURIComponent(documentId.trim());
  const doc = await wsFetch<{
    title?: string;
    body?: {
      content?: Array<{
        paragraph?: { elements?: Array<{ textRun?: { content?: string } }> };
      }>;
    };
  }>(`https://docs.googleapis.com/v1/documents/${safeId}`, token);

  const chunks: string[] = [];
  for (const el of doc.body?.content ?? []) {
    for (const run of el.paragraph?.elements ?? []) {
      if (run.textRun?.content) chunks.push(run.textRun.content);
    }
  }
  return {
    title: doc.title || 'Untitled Document',
    text: chunks.join('').trim() || '(Document is empty)',
  };
}

export async function createGoogleDoc(token: string, title: string, initialBody?: string): Promise<{ documentId: string; title: string }> {
  const created = await wsFetch<{ documentId: string; title: string }>(
    'https://docs.googleapis.com/v1/documents',
    token,
    {
      method: 'POST',
      body: JSON.stringify({ title }),
    }
  );
  if (initialBody?.trim()) {
    await wsFetch(
      `https://docs.googleapis.com/v1/documents/${encodeURIComponent(created.documentId)}:batchUpdate`,
      token,
      {
        method: 'POST',
        body: JSON.stringify({
          requests: [
            {
              insertText: {
                location: { index: 1 },
                text: initialBody.trim(),
              },
            },
          ],
        }),
      }
    );
  }
  return created;
}

export async function readGoogleSheetPreview(
  token: string,
  spreadsheetId: string
): Promise<{ title: string; sheetName: string; rows: string[][] }> {
  const safeId = encodeURIComponent(spreadsheetId.trim());
  const meta = await wsFetch<{
    properties?: { title?: string };
    sheets?: Array<{ properties?: { title?: string } }>;
  }>(`https://sheets.googleapis.com/v4/spreadsheets/${safeId}?fields=properties.title,sheets.properties.title`, token);

  const firstTab = meta.sheets?.[0]?.properties?.title;
  if (!firstTab) {
    return { title: meta.properties?.title || 'Spreadsheet', sheetName: '', rows: [] };
  }
  const range = encodeURIComponent(`'${firstTab.replace(/'/g, "''")}'!A1:F15`);
  const valuesRes = await wsFetch<{ values?: string[][] }>(
    `https://sheets.googleapis.com/v4/spreadsheets/${safeId}/values/${range}`,
    token
  );
  return {
    title: meta.properties?.title || 'Spreadsheet',
    sheetName: firstTab,
    rows: valuesRes.values ?? [],
  };
}

export async function createGoogleSheet(
  token: string,
  title: string
): Promise<{ spreadsheetId: string; spreadsheetUrl?: string }> {
  return wsFetch<{ spreadsheetId: string; spreadsheetUrl?: string }>(
    'https://sheets.googleapis.com/v4/spreadsheets',
    token,
    {
      method: 'POST',
      body: JSON.stringify({ properties: { title } }),
    }
  );
}

export async function readGoogleSlidesSummary(
  token: string,
  presentationId: string
): Promise<{ title: string; slideCount: number; slideSnippets: string[] }> {
  const safeId = encodeURIComponent(presentationId.trim());
  const deck = await wsFetch<{
    title?: string;
    slides?: Array<{
      pageElements?: Array<{
        shape?: { text?: { textElements?: Array<{ textRun?: { content?: string } }> } };
      }>;
    }>;
  }>(`https://slides.googleapis.com/v1/presentations/${safeId}`, token);

  const slideSnippets = (deck.slides ?? []).slice(0, 10).map((slide, idx) => {
    const texts: string[] = [];
    for (const el of slide.pageElements ?? []) {
      for (const te of el.shape?.text?.textElements ?? []) {
        if (te.textRun?.content) texts.push(te.textRun.content.trim());
      }
    }
    return `Slide ${idx + 1}: ${texts.filter(Boolean).join(' · ') || '(No text)'}`;
  });
  return {
    title: deck.title || 'Presentation',
    slideCount: deck.slides?.length ?? 0,
    slideSnippets,
  };
}

export async function readGoogleFormDetails(
  token: string,
  formId: string
): Promise<{ title: string; description: string; questions: string[] }> {
  const safeId = encodeURIComponent(formId.trim());
  const form = await wsFetch<{
    info?: { title?: string; description?: string };
    items?: Array<{ title?: string }>;
  }>(`https://forms.googleapis.com/v1/forms/${safeId}`, token);
  return {
    title: form.info?.title || 'Google Form',
    description: form.info?.description || '',
    questions: (form.items ?? []).map((i) => i.title || '(Untitled item)').filter(Boolean),
  };
}

// 6. Google Tasks
export async function listGoogleTasks(token: string): Promise<{
  lists: GoogleTaskListSummary[];
  tasks: GoogleTaskSummary[];
}> {
  const listRes = await wsFetch<{ items?: GoogleTaskListSummary[] }>(
    'https://tasks.googleapis.com/tasks/v1/users/@me/lists',
    token
  );
  const lists = listRes.items ?? [];
  if (lists.length === 0) return { lists: [], tasks: [] };

  const primaryList = lists[0];
  const tasksRes = await wsFetch<{
    items?: Array<{
      id: string;
      title?: string;
      notes?: string;
      due?: string;
      status?: 'needsAction' | 'completed';
    }>;
  }>(
    `https://tasks.googleapis.com/tasks/v1/lists/${encodeURIComponent(primaryList.id)}/tasks?showCompleted=true&maxResults=25`,
    token
  );

  return {
    lists,
    tasks: (tasksRes.items ?? []).map((t) => ({
      id: t.id,
      listId: primaryList.id,
      title: t.title || '(Untitled task)',
      notes: t.notes,
      due: t.due,
      status: t.status === 'completed' ? 'completed' : 'needsAction',
    })),
  };
}

export async function createGoogleTask(
  token: string,
  listId: string,
  title: string,
  notes?: string
): Promise<GoogleTaskSummary> {
  const safeList = encodeURIComponent(listId.trim() || '@default');
  const created = await wsFetch<{ id: string; title: string; notes?: string; status: 'needsAction' | 'completed' }>(
    `https://tasks.googleapis.com/tasks/v1/lists/${safeList}/tasks`,
    token,
    {
      method: 'POST',
      body: JSON.stringify({ title, notes: notes || undefined }),
    }
  );
  return {
    id: created.id,
    listId: listId || '@default',
    title: created.title,
    notes: created.notes,
    status: created.status,
  };
}

export async function toggleGoogleTaskStatus(
  token: string,
  task: GoogleTaskSummary
): Promise<GoogleTaskSummary> {
  const nextStatus = task.status === 'completed' ? 'needsAction' : 'completed';
  const safeList = encodeURIComponent(task.listId);
  const safeTask = encodeURIComponent(task.id);
  const updated = await wsFetch<{ id: string; title: string; status: 'needsAction' | 'completed' }>(
    `https://tasks.googleapis.com/tasks/v1/lists/${safeList}/tasks/${safeTask}`,
    token,
    {
      method: 'PATCH',
      body: JSON.stringify({ status: nextStatus }),
    }
  );
  return { ...task, status: updated.status };
}

export async function deleteGoogleTask(token: string, listId: string, taskId: string): Promise<void> {
  await wsFetch(
    `https://tasks.googleapis.com/tasks/v1/lists/${encodeURIComponent(listId)}/tasks/${encodeURIComponent(taskId)}`,
    token,
    { method: 'DELETE' }
  );
}

// 7. Google Contacts (People API)
export async function listGoogleContacts(token: string, maxResults = 30): Promise<ContactSummary[]> {
  const params = new URLSearchParams({
    personFields: 'names,emailAddresses,phoneNumbers',
    pageSize: String(maxResults),
  });
  const data = await wsFetch<{
    connections?: Array<{
      resourceName: string;
      names?: Array<{ displayName?: string }>;
      emailAddresses?: Array<{ value?: string }>;
      phoneNumbers?: Array<{ value?: string }>;
    }>;
  }>(`https://people.googleapis.com/v1/people/me/connections?${params.toString()}`, token);

  return (data.connections ?? []).map((p) => ({
    resourceName: p.resourceName,
    name: p.names?.[0]?.displayName || p.emailAddresses?.[0]?.value || 'Unnamed contact',
    email: p.emailAddresses?.[0]?.value,
    phone: p.phoneNumbers?.[0]?.value,
  }));
}
