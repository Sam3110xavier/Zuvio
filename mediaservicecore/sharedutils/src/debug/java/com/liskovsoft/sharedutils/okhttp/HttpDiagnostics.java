package com.liskovsoft.sharedutils.okhttp;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import com.localebro.okhttpprofiler.OkHttpProfilerInterceptor;

final class HttpDiagnostics {
    private HttpDiagnostics() {}

    static void configure(OkHttpClient.Builder builder, boolean enableProfiler) {
        if (enableProfiler) {
            builder.addInterceptor(new OkHttpProfilerInterceptor());
        }
        HttpLoggingInterceptor logger = new HttpLoggingInterceptor();
        logger.setLevel(HttpLoggingInterceptor.Level.BODY);
        builder.addInterceptor(logger);
    }
}
