package com.dragonblockentities.internal.gecko.molang;

/** A precompiled scalar. Parsing and variable binding happen only when a clip loads. */
@FunctionalInterface
public interface IValue {
    double get();
}
