package com.cantte.cetus.domain.model;

/**
 * The cash register a POS ticket was sold at.
 *
 * @param plate    inventory plate that identifies the register
 * @param location where the register is, usually the store
 * @param cashier  names of the cashier or salesperson
 * @param type     kind of register, in the seller's own words
 * @param saleCode the sale's code in the seller's POS
 */
public record PosRegister(String plate, String location, String cashier, String type, String saleCode) {}
