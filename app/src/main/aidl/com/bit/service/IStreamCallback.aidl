package com.bit.service;

interface IStreamCallback {
    oneway void onDelta(String chunkJson);
    oneway void onToolCall(String toolCallJson);
    oneway void onDone(String metricsJson);
    oneway void onError(String message);
}
