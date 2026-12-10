package android.print;

import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;

import java.io.File;

/**
 * Menulis hasil cetak WebView langsung ke file PDF (tanpa dialog cetak).
 * Berada di paket android.print karena LayoutResultCallback/WriteResultCallback
 * hanya dapat diturunkan dari paket tersebut. Harus dipanggil dari thread utama.
 */
public final class PdfExporter {

    public interface Listener {
        void onFinished(boolean ok, String message);
    }

    private PdfExporter() {
    }

    public static void export(final PrintDocumentAdapter adapter,
                              final PrintAttributes attrs,
                              final File out,
                              final Listener listener) {
        adapter.onLayout(null, attrs, new CancellationSignal(), new PrintDocumentAdapter.LayoutResultCallback() {
            @Override
            public void onLayoutFinished(PrintDocumentInfo info, boolean changed) {
                try {
                    final ParcelFileDescriptor pfd = ParcelFileDescriptor.open(out,
                            ParcelFileDescriptor.MODE_READ_WRITE
                                    | ParcelFileDescriptor.MODE_CREATE
                                    | ParcelFileDescriptor.MODE_TRUNCATE);
                    adapter.onWrite(new PageRange[]{PageRange.ALL_PAGES}, pfd, new CancellationSignal(),
                            new PrintDocumentAdapter.WriteResultCallback() {
                                @Override
                                public void onWriteFinished(PageRange[] pages) {
                                    closeQuietly(pfd);
                                    adapter.onFinish();
                                    listener.onFinished(true, null);
                                }

                                @Override
                                public void onWriteFailed(CharSequence error) {
                                    closeQuietly(pfd);
                                    adapter.onFinish();
                                    listener.onFinished(false, error == null ? "gagal menulis PDF" : error.toString());
                                }

                                @Override
                                public void onWriteCancelled() {
                                    closeQuietly(pfd);
                                    adapter.onFinish();
                                    listener.onFinished(false, "dibatalkan");
                                }
                            });
                } catch (Exception e) {
                    listener.onFinished(false, String.valueOf(e.getMessage()));
                }
            }

            @Override
            public void onLayoutFailed(CharSequence error) {
                listener.onFinished(false, error == null ? "gagal menyusun halaman" : error.toString());
            }

            @Override
            public void onLayoutCancelled() {
                listener.onFinished(false, "dibatalkan");
            }
        }, null);
    }

    private static void closeQuietly(ParcelFileDescriptor pfd) {
        try {
            pfd.close();
        } catch (Exception ignored) {
        }
    }
}
