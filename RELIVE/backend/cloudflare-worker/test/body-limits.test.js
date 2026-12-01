import test from "node:test";
import assert from "node:assert/strict";
import { readBoundedBytes, readBoundedJson } from "../src/body-limits.js";
import worker from "../src/index.js";

function streamOf(bytes) {
  return new ReadableStream({
    start(controller) {
      controller.enqueue(bytes);
      controller.close();
    }
  });
}

test("accepts a JSON request within the byte limit", async () => {
  const request = {
    headers: new Headers(),
    body: streamOf(new TextEncoder().encode('{"message":"bonjour"}'))
  };
  const result = await readBoundedJson(request, 64);
  assert.equal(result.tooLarge, false);
  assert.deepEqual(result.value, { message: "bonjour" });
});

test("rejects a streamed request that exceeds the byte limit without Content-Length", async () => {
  const request = {
    headers: new Headers(),
    body: streamOf(new Uint8Array(65))
  };
  const result = await readBoundedJson(request, 64);
  assert.equal(result.tooLarge, true);
  assert.equal(result.value, null);
});

test("rejects an oversized declared request before reading its body", async () => {
  const request = {
    headers: new Headers({ "Content-Length": "65" }),
    body: null
  };
  const result = await readBoundedJson(request, 64);
  assert.equal(result.tooLarge, true);
  assert.equal(result.value, null);
});

test("rejects malformed UTF-8 and malformed JSON", async () => {
  const invalidJson = {
    headers: new Headers(),
    body: streamOf(new TextEncoder().encode("{invalid"))
  };
  await assert.rejects(readBoundedJson(invalidJson, 64), SyntaxError);

  const invalidUtf8 = {
    headers: new Headers(),
    body: streamOf(new Uint8Array([0xc3, 0x28]))
  };
  await assert.rejects(readBoundedJson(invalidUtf8, 64), TypeError);
});

test("accepts audio at the exact limit and rejects a stream one byte over", async () => {
  const exact = await readBoundedBytes(streamOf(new Uint8Array(64)), 64);
  assert.equal(exact.byteLength, 64);
  await assert.rejects(readBoundedBytes(streamOf(new Uint8Array(65)), 64), RangeError);
});


function workerEnv(overrides = {}) {
  return {
    RELIVE_ACCESS_TOKEN: "test-relive-token",
    RATE_LIMITER: { limit: async () => ({ success: true }) },
    ...overrides
  };
}

function workerRequest(path, bodyStream, token = "test-relive-token") {
  return new Request("https://relive.example" + path, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-RELIVE-ACCESS": token,
      "CF-Connecting-IP": "192.0.2.10"
    },
    body: bodyStream,
    duplex: "half"
  });
}

test("chat Worker rejects an oversized streamed request without Content-Length", async () => {
  const payload = JSON.stringify({ message: "x".repeat(24_100), language: "fr-FR" });
  const request = workerRequest(
    "/chat",
    streamOf(new TextEncoder().encode(payload))
  );
  const response = await worker.fetch(
    request,
    workerEnv({ GROQ_API_KEY: "test-groq-key", GROQ_MODEL: "test-model" })
  );
  assert.equal(response.status, 413);
});

test("speech Worker rejects an oversized streamed audio response without Content-Length", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(
    streamOf(new Uint8Array(8 * 1024 * 1024 + 1)),
    { status: 200, headers: { "Content-Type": "audio/mpeg" } }
  );
  try {
    const request = workerRequest(
      "/speech",
      streamOf(new TextEncoder().encode(JSON.stringify({
        text: "Bonjour Chama",
        language: "fr-FR"
      })))
    );
    const response = await worker.fetch(
      request,
      workerEnv({
        ELEVENLABS_API_KEY: "test-provider-key",
        CHAMA_VOICE_ID: "voice-test"
      })
    );
    assert.equal(response.status, 502);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
