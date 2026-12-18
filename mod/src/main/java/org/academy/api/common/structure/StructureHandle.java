package org.academy.api.common.structure;

import java.util.UUID;

public interface StructureHandle {

    StructureRef reference();

    StructureLifecycle lifecycle();

    UUID runtimeId();

    long geometryRevision();

    StructurePose pose();

    void setPose(StructurePose pose);

    StructureWorldAccess world();
}
