package com.cantte.cetus.domain.model;

/**
 * What a POS ticket records about its sale besides what every document does. Stored as an immutable snapshot.
 *
 * @param register    the cash register it was sold at
 * @param buyerPoints loyalty points the buyer has; 0 when the seller has no such program
 */
public record PosSale(PosRegister register, long buyerPoints) {}
