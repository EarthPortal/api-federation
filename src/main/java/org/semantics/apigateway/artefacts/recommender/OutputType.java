package org.semantics.apigateway.artefacts.recommender;

/**
 * Values accepted by the {@code output_type} parameter of /recommender
 * {@code code} is the value the OntoPortal recommender expects
 */
public enum OutputType {
    ontologies("1"),
    sets("2");

    private final String code;

    OutputType(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
