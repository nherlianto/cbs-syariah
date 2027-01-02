package id.cbs.syariah.eod;

/** What became of an EOD run. */
enum EodStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    /** The application stopped during the run. Stored only once another run replaces it. */
    INTERRUPTED
}
