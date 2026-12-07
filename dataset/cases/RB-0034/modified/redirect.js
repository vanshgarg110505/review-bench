function postLoginTarget(next) {
  if (typeof next !== 'string') {
    return '/dashboard';
  }
  const isRelative = next.startsWith('/') && !next.startsWith('//') && !next.includes('\\');
  return isRelative ? next : '/dashboard';
}

module.exports = { postLoginTarget };
