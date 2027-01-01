const releases = 'https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases';

function asset(value, extension) {
  if (!value || !Number.isSafeInteger(value.bytes) || value.bytes <= 0 ||
      typeof value.name !== 'string' || !value.name.trim() ||
      !/^[0-9a-f]{64}$/i.test(value.sha256) || typeof value.file !== 'string' ||
      !/^[\w.-]+$/.test(value.file) || !value.file.endsWith(extension)) return null;
  const from = typeof value.from === 'string' && value.from.startsWith(releases + '/download/')
    ? value.from.slice(releases.length + '/download/'.length).split('/') : [];
  const [tag, file] = from;
  if (from.length !== 2 || !/^[\w.-]+$/.test(tag) || !/^[\w.-]+$/.test(file) || !file.endsWith(extension)) return null;
  // The hosted APK uses its own historically stable storage filename. The
  // Windows button goes directly to GitHub and must describe that exact asset.
  if (extension === '.exe' && file !== value.file) return null;
  const checksum = typeof value.checksumFile === 'string' && /^[\w.-]+$/.test(value.checksumFile)
    ? `${releases}/download/${tag}/${value.checksumFile}` : null;
  return { ...value, checksum, notes: `${releases}/tag/${tag}` };
}

export function downloadInfo(apk, exe) {
  const android = asset(apk, '.apk'), windows = asset(exe, '.exe');
  return {
    android: android && /^\d+\.\d+\.\d+-beta\.\d+$/.test(android.version) ? android : null,
    windows: windows?.arch === 'x64' && typeof windows.signed === 'boolean' ? windows : null,
  };
}
