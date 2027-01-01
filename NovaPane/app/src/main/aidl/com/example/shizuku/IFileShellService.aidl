package com.example.shizuku;

import android.os.ParcelFileDescriptor;

/**
 * Runs inside the Shizuku user-service process (UID 2000 shell via ADB, or
 * UID 0 when Shizuku is backed by root). File contents are passed back as
 * ParcelFileDescriptors instead of byte arrays so large files do not hit
 * the ~1 MB Binder transaction limit.
 */
interface IFileShellService {
    /** Runs a shell command, returns output followed by "__EXIT__:<code>". */
    String execCapture(String command);

    /** Opens a file for reading as the privileged identity. */
    ParcelFileDescriptor openRead(String path);

    /** Opens (creating/truncating) a file for writing as the privileged identity. */
    ParcelFileDescriptor openWrite(String path);

    int getUid();

    void destroy();
}
