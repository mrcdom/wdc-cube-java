package br.com.wdc.framework.api;

/** The HTTP method of an action, which says what it guarantees. */
public enum HttpMethod {

    /** Reads: no transaction of its own; a client may repeat it. */
    GET,

    /** Writes, as do the others: one transaction, carried out once per call ({@value Api#REQUEST_ID_HEADER}). */
    POST,

    PUT,

    PATCH,

    DELETE;

    /** Whether it changes data: it runs inside a transaction, and is carried out once per call. */
    public boolean isWrite() {
        return this != GET;
    }

}
