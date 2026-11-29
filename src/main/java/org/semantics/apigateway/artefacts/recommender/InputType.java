package org.semantics.apigateway.artefacts.recommender;

/**
 * Values accepted by the {@code input_type} parameter of /recommender
 * {@code code} is the value the OntoPortal recommender expects
 */
public enum InputType {
    text("1"),
    keywords("2");

    private final String code;

    InputType(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
