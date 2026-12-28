package br.com.wdc.framework.cube;

/** How an alert reads: the views pick its icon and colour from it. */
public enum AlertSeverity {
    /** Something to know, neither good nor bad. */
    INFO,
    /** What the user asked for was done. */
    SUCCESS,
    /** Something may need the user's attention. */
    WARNING,
    /** What the user asked for failed. */
    ERROR
}
