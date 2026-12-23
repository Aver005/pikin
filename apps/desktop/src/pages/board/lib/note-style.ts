export type NoteStyle =
  | { look: "link"; host: string; rest: string }
  | { look: "short"; text: string }
  | { look: "code"; text: string }
  | { look: "titled"; title: string; body: string }
  | { look: "plain"; text: string };

const SHORT = 26;
const TITLE = 48;
/** Строки, которые не встречаются в обычной речи: скобки кода, стрелки, команды. */
const CODE_LINE =
  /[{};]\s*$|^\s*(?:<\/?\w|import |const |let |def |fn |\$ |git |npm |bun |docker |sudo )|=>/;

/** Как показать текст, чтобы его узнали с одного взгляда. */
export function noteStyle(raw: string): NoteStyle {
  const text = raw.trim();
  const link = asLink(text);
  if (link) return link;

  const lines = text.split("\n");
  if (lines.length === 1 && text.length <= SHORT) return { look: "short", text };
  const code = lines.filter((line) => CODE_LINE.test(line)).length;
  if (code > 0 && code >= lines.filter((line) => line.trim()).length / 3)
    return { look: "code", text };

  const [title = "", ...rest] = lines;
  const body = rest.join("\n").trim();
  if (body && title.trim().length <= TITLE) return { look: "titled", title: title.trim(), body };
  return { look: "plain", text };
}

function asLink(text: string): NoteStyle | null {
  if (!/^https?:\/\/\S+$/.test(text) || !URL.canParse(text)) return null;
  const { host, pathname, search } = new URL(text);
  const rest = safeDecode(pathname + search).replace(/^\/$/, "");
  return { look: "link", host: host.replace(/^www\./, ""), rest };
}

// Кривой процент в адресе — не повод терять карточку.
function safeDecode(path: string): string {
  try {
    return decodeURI(path);
  } catch {
    return path;
  }
}
