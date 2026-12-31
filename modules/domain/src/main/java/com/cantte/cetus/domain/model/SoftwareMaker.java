package com.cantte.cetus.domain.model;

/**
 * Who made the software that issues an electronic POS ticket, printed on it by law (Res. 000227 de 2025,
 * art. 1.5.1.3.2.4, num. 10).
 *
 * @param personName   names of the maker or of who represents it
 * @param legalName    legal name of the maker
 * @param softwareName commercial name of the software
 */
public record SoftwareMaker(String personName, String legalName, String softwareName) {}
