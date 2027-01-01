package com.liskovsoft.sharedutils.okhttp;

import okhttp3.OkHttpClient;

final class HttpDiagnostics {
    private HttpDiagnostics() {}

    static void configure(OkHttpClient.Builder builder, boolean enableProfiler) {
        // Release clients use only the production interceptors.
    }
}
