export function isProtectedUpload(url: string): boolean {
  try {
    return new URL(url, window.location.href).pathname.startsWith("/uploads/");
  } catch {
    return false;
  }
}

export async function fetchFileBlob(url: string, token: string | null): Promise<Blob> {
  if (isProtectedUpload(url) && !token) {
    throw new Error("Sign in to access this file.");
  }
  const response = await fetch(url, {
    headers: isProtectedUpload(url) && token
      ? { Authorization: `Bearer ${token}` }
      : undefined,
  });
  if (!response.ok) throw new Error(`File request failed (${response.status}).`);
  return response.blob();
}

export async function openProtectedFile(
  url: string,
  token: string | null,
  fileName?: string,
): Promise<void> {
  const newWindow = fileName ? null : window.open("about:blank", "_blank");
  if (newWindow) newWindow.opener = null;
  let blob: Blob;
  try {
    blob = await fetchFileBlob(url, token);
  } catch (error) {
    newWindow?.close();
    throw error;
  }
  const objectUrl = URL.createObjectURL(blob);
  if (fileName) {
    const anchor = document.createElement("a");
    anchor.href = objectUrl;
    anchor.download = fileName;
    anchor.click();
    window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
    return;
  }
  if (newWindow) newWindow.location.href = objectUrl;
  window.setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000);
}
