package com.underdesk.app;

import android.content.Intent;

import androidx.core.content.ContextCompat;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Lets the page ask for the background service while it has work to do.
 * The page counts its own jobs, so start and stop are only called at the
 * first job and when the last one ends.
 */
@CapacitorPlugin(name = "KeepAlive")
public class KeepAlivePlugin extends Plugin {

    @PluginMethod
    public void start(PluginCall call) {
        try {
            Intent intent = new Intent(getContext(), KeepAliveService.class);
            ContextCompat.startForegroundService(getContext(), intent);
            // The WebView pauses its JavaScript timers when the app leaves the
            // screen. Resuming them keeps the download and reply code running.
            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    if (getBridge() != null && getBridge().getWebView() != null) {
                        getBridge().getWebView().resumeTimers();
                    }
                });
            }
            call.resolve();
        } catch (RuntimeException error) {
            // Android can refuse to start a foreground service in some states.
            // The work still runs while the app is open, so this is not fatal.
            call.resolve();
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        // stopService, not startForegroundService: starting a foreground service
        // and then not calling startForeground() makes Android kill the app.
        try {
            getContext().stopService(new Intent(getContext(), KeepAliveService.class));
        } catch (RuntimeException ignored) {
            // Already stopped.
        }
        call.resolve();
    }
}
