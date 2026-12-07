export function uniqueIds(ids: string[]): string[] {
  return ids.filter((id, index) => ids.indexOf(id) === index);
}

export function intersect(a: string[], b: string[]): string[] {
  return a.filter((id) => b.includes(id));
}
