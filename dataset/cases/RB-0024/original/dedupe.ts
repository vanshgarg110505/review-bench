export function uniqueIds(ids: string[]): string[] {
  return Array.from(new Set(ids));
}

export function intersect(a: string[], b: string[]): string[] {
  const lookup = new Set(b);
  return a.filter((id) => lookup.has(id));
}
