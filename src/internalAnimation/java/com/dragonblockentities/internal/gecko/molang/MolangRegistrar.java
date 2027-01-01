package com.dragonblockentities.internal.gecko.molang;

public final class MolangRegistrar {
    private MolangRegistrar() {}

    private static final MolangParser PARSER = new MolangParser();

    public static MolangParser getParser() {
        return PARSER;
    }
}
