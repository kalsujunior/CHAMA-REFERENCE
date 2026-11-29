import test from "node:test";
import assert from "node:assert/strict";
import { readBoundedBytes, readBoundedJson } from "../src/body-limits.js";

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
