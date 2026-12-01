export async function readBoundedBytes(stream, maxBytes) {
  if (!Number.isSafeInteger(maxBytes) || maxBytes < 0) {
    throw new RangeError("Invalid maximum body size");
  }
  if (!stream) return new Uint8Array(0);

  const reader = stream.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      const chunk = value instanceof Uint8Array ? value : new Uint8Array(value);
      total += chunk.byteLength;
      if (total > maxBytes) {
        await reader.cancel();
        throw new RangeError("Body exceeds maximum size");
      }
      chunks.push(chunk);
    }
  } finally {
    reader.releaseLock();
  }

  const result = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    result.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return result;
}

export async function readBoundedJson(request, maxBytes) {
  const declaredLengthHeader = request.headers.get("Content-Length");
  if (declaredLengthHeader !== null) {
    const declaredLength = Number(declaredLengthHeader);
    if (Number.isFinite(declaredLength) && declaredLength > maxBytes) {
      return { tooLarge: true, value: null };
    }
  }

  try {
    const bytes = await readBoundedBytes(request.body, maxBytes);
    const source = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
    return { tooLarge: false, value: JSON.parse(source) };
  } catch (error) {
    if (error instanceof RangeError && error.message === "Body exceeds maximum size") {
      return { tooLarge: true, value: null };
    }
    throw error;
  }
}
