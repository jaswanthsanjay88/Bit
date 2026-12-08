package com.bit.service;

import com.bit.service.IModelLoadCallback;
import com.bit.service.IStreamCallback;

interface IBitEngine {
    String probeHardware();
    String validateContract(String manifestJson);
    void loadModel(String modelId, String manifestJson, long memoryBudgetBytes, IModelLoadCallback callback);
    void streamChat(String requestJson, IStreamCallback callback);
    void stopStream();
    void evictActiveSlot();
    String getActiveSlotInfo();
}
