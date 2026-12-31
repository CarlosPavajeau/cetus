package com.cantte.cetus.api.documents;

import java.util.List;

/** What every note request shares: why it corrects a document and what goes with it. */
public interface CorrectionRequest {

    Enum<?> concept();

    String description();

    String externalReference();

    List<String> notes();
}
