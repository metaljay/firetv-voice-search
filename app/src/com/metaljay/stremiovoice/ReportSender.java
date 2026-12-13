package com.metaljay.stremiovoice;

/**
 * The one place a problem report is handed on. Opening Help uploads the log to dpaste.com
 * ({@link LogUpload}) and shows a QR code for it; if that fails, the screen shows a code that opens a
 * new issue with a trimmed log (ReportBuilder.fallbackUrl), which the person submits from their phone
 * with their own GitHub account. If an automatic sender is added later (for example through
 * a GitHub App), it goes in {@link #send}, and the screen needs no change: it shows the QR code
 * whenever send says the report was not posted.
 */
final class ReportSender {

    /** Where reports go: this project's own Issues page. The one place to change it. */
    static final String REPORT_REPO = "metaljay/firetv-voice-search";

    /**
     * The page the Help screen's QR code opens (docs/log/index.html, served by GitHub Pages); the paste's
     * id goes after the "#", which a browser never sends to a server. The one place to change it.
     */
    static final String LOG_PAGE = "https://metaljay.github.io/firetv-voice-search/log/#";

    /** What came of an attempt to post the report. */
    static final class Result {
        final boolean posted;
        final int issueNumber;
        /** Why it was not posted, for the screen; null when it was, or when no attempt is made. */
        final String why;

        Result(boolean posted, int issueNumber, String why) {
            this.posted = posted;
            this.issueNumber = issueNumber;
            this.why = why;
        }
    }

    private ReportSender() {}

    /** Tries to post the report. Blocks, so never call it on the main thread. Not posted for now. */
    static Result send(String title, String body) {
        return new Result(false, 0, null);
    }
}
