"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.mockLiveProvider = exports.MockLiveProvider = void 0;
class MockLiveProvider {
    async schedule(_input) {
        return {
            provider: "mock",
            status: "mock_scheduled",
            liveEnabled: false,
            joinUrl: null,
            recordingPath: null,
        };
    }
}
exports.MockLiveProvider = MockLiveProvider;
exports.mockLiveProvider = new MockLiveProvider();
