package br.com.wdc.store.presentation;

@SuppressWarnings("java:S1214")
public interface StorageKeys {

    /** The token that remembers a sign-in, in the secure persistent scope: the next start resumes the session. */
    String AUTH_TOKEN = "auth.token";

    /** The cart, in the session scope: it survives a page reload, not the end of the session. */
    String CART = "cart";

}
