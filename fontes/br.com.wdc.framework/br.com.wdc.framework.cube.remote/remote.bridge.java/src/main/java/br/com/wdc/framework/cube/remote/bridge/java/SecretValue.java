package br.com.wdc.framework.cube.remote.bridge.java;

/**
 * A form value that travels ciphered ({@code p.password}): it is ciphered when its request goes out, with the key of
 * the socket it goes on, so a request sent again on a new socket is ciphered again.
 *
 * @param text the value in clear
 */
public record SecretValue(String text) {

    @Override
    public String toString() {
        return "SecretValue[***]";
    }
}
