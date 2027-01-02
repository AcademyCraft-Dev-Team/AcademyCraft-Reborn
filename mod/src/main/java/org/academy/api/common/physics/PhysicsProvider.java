package org.academy.api.common.physics;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;

import java.util.*;

public interface PhysicsProvider {
    private static void requireEpoch(long epoch) {
        if (epoch < 1) throw new IllegalArgumentException("World epoch must be positive");
    }

    private static boolean differentWorlds(PhysicsObjectRef first, PhysicsObjectRef second) {
        return !first.providerId().equals(second.providerId()) || !first.worldId().equals(second.worldId())
                || first.worldEpoch() != second.worldEpoch();
    }

    private static void requireKind(PhysicsObjectRef reference, PhysicsObjectRef.Kind kind) {
        if (Objects.requireNonNull(reference, "reference").kind() != kind) {
            throw new IllegalArgumentException("Wrong physics object kind");
        }
    }

    private static void requireText(String value, String name) {
        if (Objects.requireNonNull(value, name).isBlank()) throw new IllegalArgumentException(name + " is blank");
    }

    private static void finite(Vec3 value, String name) {
        Objects.requireNonNull(value, name);
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    private static void positive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0)
            throw new IllegalArgumentException(name + " must be positive and finite");
    }

    private static void nonnegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0)
            throw new IllegalArgumentException(name + " must be nonnegative and finite");
    }

    Descriptor descriptor();

    PhysicsResult<World> openWorld(WorldRequest request);

    enum Capability {
        RIGID_BODY, SOFT_MASS_SPRING, SOFT_XPBD, FLUID_SPH,
        RIGID_SOFT_COUPLING, RIGID_FLUID_COUPLING, SOFT_FLUID_COUPLING,
        SHAPE_QUERY, CONTACT_EVENTS, COVERAGE_PAUSE, ATOMIC_COMMAND_BATCH, BATCH_SNAPSHOT
    }

    enum Readiness {
        SCAFFOLD_UNAVAILABLE,
        LIVE_EXTERNAL_UNWIRED,
        READY
    }

    enum SoftSolver {MASS_SPRING, XPBD}

    enum QueryKind {OVERLAP, SWEEP}

    interface World extends AutoCloseable {
        Identity provider();

        UUID id();

        long epoch();

        boolean isClosed();

        PhysicsResult<CreateReceipt> create(CreateBatch batch);

        PhysicsResult<PhysicsResult.Done> remove(long expectedEpoch, UUID operationId, PhysicsObjectRef object);

        PhysicsResult<QueryResult> query(ShapeQuery query);

        PhysicsResult<TerrainReceipt> publishTerrain(TerrainPublication publication);

        PhysicsResult<PhysicsResult.Done> configure(long expectedEpoch, Settings settings);

        PhysicsResult<StepReceipt> step(StepRequest request);

        PhysicsResult<BatchReceipt> applyBatch(CommandBatch batch);

        PhysicsResult<Snapshot> snapshot(SnapshotRequest request);

        PhysicsResult<ContactBatch> contacts(ContactRequest request);

        @Override
        void close();
    }

    sealed interface ObjectSpec permits RigidSpec, SoftSpec, FluidSpec {
        PhysicsObjectRef reference();
    }

    sealed interface Command permits Impulse, Velocity, Pause {
        PhysicsObjectRef target();
    }

    sealed interface ObjectState permits RigidState, ParticleState {
        PhysicsObjectRef reference();
    }

    sealed interface ContactTarget permits ObjectTarget, TerrainTarget {
    }

    record Identity(String id, String engine, String version, String sourceRevision, int abiVersion) {
        public Identity {
            requireText(id, "id");
            requireText(engine, "engine");
            requireText(version, "version");
            requireText(sourceRevision, "sourceRevision");
            if (abiVersion < 0) throw new IllegalArgumentException("Negative ABI version");
        }
    }

    record Descriptor(Identity identity, Readiness readiness, Set<Capability> available,
                      Set<Capability> planned, String diagnostic) {
        public Descriptor {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(readiness, "readiness");
            available = Set.copyOf(available);
            planned = Set.copyOf(planned);
            requireText(diagnostic, "diagnostic");
            if (readiness != Readiness.READY && !available.isEmpty()) {
                throw new IllegalArgumentException("An unwired provider cannot advertise executable capabilities");
            }
        }
    }

    record Budget(int rigidBodies, int colliderParts, int joints, int softNodes, int softConstraints,
                  int fluidParticles, int neighborPairs, int contactRecords, int commands,
                  int snapshotBytes) {
        public Budget {
            if (rigidBodies < 0 || colliderParts < 0 || joints < 0 || softNodes < 0
                    || softConstraints < 0 || fluidParticles < 0 || neighborPairs < 0
                    || contactRecords < 0 || commands < 0 || snapshotBytes < 0) {
                throw new IllegalArgumentException("Physics budgets cannot be negative");
            }
        }
    }

    record WorldRequest(UUID worldId, long epoch, Vec3 gravity, Budget budget,
                        Set<Capability> requiredCapabilities) {
        public WorldRequest {
            Objects.requireNonNull(worldId, "worldId");
            requireEpoch(epoch);
            finite(gravity, "gravity");
            Objects.requireNonNull(budget, "budget");
            requiredCapabilities = Set.copyOf(requiredCapabilities);
        }
    }

    record Settings(Vec3 gravity, int solverIterations, int maximumCcdSubsteps, int workerLimit) {
        public Settings {
            finite(gravity, "gravity");
            if (solverIterations < 1 || maximumCcdSubsteps < 0 || workerLimit < 1) {
                throw new IllegalArgumentException("Invalid solver settings");
            }
        }
    }

    record StepRequest(long epoch, long sequence, double durationSeconds, int substeps) {
        public StepRequest {
            requireEpoch(epoch);
            if (sequence < 1 || !Double.isFinite(durationSeconds) || durationSeconds <= 0
                    || durationSeconds > 0.1 || substeps < 1 || substeps > 16) {
                throw new IllegalArgumentException("Invalid physics step");
            }
        }
    }

    record StepReceipt(long epoch, long sequence, double advancedSeconds, int pausedObjects) {
        public StepReceipt {
            requireEpoch(epoch);
            if (sequence < 1 || !Double.isFinite(advancedSeconds) || advancedSeconds < 0
                    || pausedObjects < 0) throw new IllegalArgumentException("Invalid step receipt");
        }
    }

    record GeometryKey(UUID id, long revision) {
        public GeometryKey {
            Objects.requireNonNull(id, "id");
            if (revision < 0) throw new IllegalArgumentException("Negative geometry revision");
        }
    }

    record ContactMaterial(double friction, double restitution) {
        public ContactMaterial {
            nonnegative(friction, "friction");
            nonnegative(restitution, "restitution");
            if (restitution > 1) throw new IllegalArgumentException("Restitution exceeds one");
        }
    }

    record BoxShape(StructurePose localPose, Vec3 halfExtents, ContactMaterial material) {
        public BoxShape {
            Objects.requireNonNull(localPose, "localPose");
            Objects.requireNonNull(material, "material");
            finite(halfExtents, "halfExtents");
            if (halfExtents.x <= 0 || halfExtents.y <= 0 || halfExtents.z <= 0) {
                throw new IllegalArgumentException("Box half extents must be positive");
            }
        }
    }

    record Geometry(GeometryKey key, List<BoxShape> boxes) {
        public Geometry {
            Objects.requireNonNull(key, "key");
            boxes = List.copyOf(boxes);
        }
    }

    record RigidSpec(PhysicsObjectRef reference, StructurePose pose, Geometry geometry, double density,
                     Vec3 linearVelocity, Vec3 angularVelocity, boolean ccd) implements ObjectSpec {
        public RigidSpec {
            requireKind(reference, PhysicsObjectRef.Kind.RIGID);
            Objects.requireNonNull(pose, "pose");
            Objects.requireNonNull(geometry, "geometry");
            positive(density, "density");
            finite(linearVelocity, "linearVelocity");
            finite(angularVelocity, "angularVelocity");
            if (geometry.boxes().isEmpty()) throw new IllegalArgumentException("Rigid geometry is empty");
        }
    }

    record ParticleSeed(Vec3 position, Vec3 velocity, double mass, boolean pinned) {
        public ParticleSeed {
            finite(position, "position");
            finite(velocity, "velocity");
            positive(mass, "mass");
        }
    }

    record DistanceLink(int first, int second, double restLength, double stiffness,
                        double compliance, double damping) {
        public DistanceLink {
            if (first < 0 || second < 0 || first == second) throw new IllegalArgumentException("Invalid particle edge");
            positive(restLength, "restLength");
            nonnegative(stiffness, "stiffness");
            nonnegative(compliance, "compliance");
            nonnegative(damping, "damping");
        }
    }

    record SoftSpec(PhysicsObjectRef reference, GeometryKey topology, SoftSolver solver,
                    List<ParticleSeed> particles, List<DistanceLink> links) implements ObjectSpec {
        public SoftSpec {
            requireKind(reference, PhysicsObjectRef.Kind.SOFT);
            Objects.requireNonNull(topology, "topology");
            Objects.requireNonNull(solver, "solver");
            particles = List.copyOf(particles);
            links = List.copyOf(links);
            if (particles.isEmpty()) throw new IllegalArgumentException("Soft body has no particles");
            int count = particles.size();
            if (links.stream().anyMatch(link -> link.first() >= count || link.second() >= count)) {
                throw new IllegalArgumentException("Soft edge references a missing particle");
            }
        }
    }

    record FluidMaterial(double restDensity, double viscosity, double surfaceTension,
                         double smoothingRadius, double pressureStiffness) {
        public FluidMaterial {
            positive(restDensity, "restDensity");
            nonnegative(viscosity, "viscosity");
            nonnegative(surfaceTension, "surfaceTension");
            positive(smoothingRadius, "smoothingRadius");
            positive(pressureStiffness, "pressureStiffness");
        }
    }

    record FluidSpec(PhysicsObjectRef reference, GeometryKey topology, FluidMaterial material,
                     List<ParticleSeed> particles) implements ObjectSpec {
        public FluidSpec {
            requireKind(reference, PhysicsObjectRef.Kind.FLUID);
            Objects.requireNonNull(topology, "topology");
            Objects.requireNonNull(material, "material");
            particles = List.copyOf(particles);
            if (particles.isEmpty() || particles.stream().anyMatch(ParticleSeed::pinned)) {
                throw new IllegalArgumentException("Fluid requires free particles");
            }
        }
    }

    record CreateBatch(long epoch, UUID operationId, List<ObjectSpec> objects) {
        public CreateBatch {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            objects = List.copyOf(objects);
            if (objects.isEmpty()) throw new IllegalArgumentException("Create batch is empty");
            var first = objects.getFirst().reference();
            if (first.worldEpoch() != epoch
                    || objects.stream().anyMatch(object -> differentWorlds(first, object.reference()))) {
                throw new IllegalArgumentException("Mixed create worlds");
            }
            var ids = new HashSet<UUID>();
            for (var object : objects) {
                if (!ids.add(object.reference().objectId()))
                    throw new IllegalArgumentException("Duplicate object identity");
            }
        }
    }

    record CreateReceipt(long epoch, UUID operationId, List<PhysicsObjectRef> created) {
        public CreateReceipt {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            created = List.copyOf(created);
            if (created.isEmpty() || created.stream().anyMatch(ref -> ref.worldEpoch() != epoch)
                    || created.stream().map(PhysicsObjectRef::objectId).distinct().count() != created.size()) {
                throw new IllegalArgumentException("Invalid create receipt");
            }
            var first = created.getFirst();
            if (created.stream().anyMatch(ref -> differentWorlds(first, ref))) {
                throw new IllegalArgumentException("Mixed create receipt worlds");
            }
        }
    }

    record ShapeQuery(long epoch, QueryKind kind, Geometry geometry, StructurePose from,
                      StructurePose to, Set<PhysicsObjectRef.Kind> objectKinds, boolean terrain,
                      List<PhysicsObjectRef> ignoredObjects, int capacity) {
        public ShapeQuery {
            requireEpoch(epoch);
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(geometry, "geometry");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            objectKinds = Set.copyOf(objectKinds);
            ignoredObjects = List.copyOf(ignoredObjects);
            if (capacity < 1 || geometry.boxes().isEmpty()
                    || (kind == QueryKind.OVERLAP && !from.equals(to))
                    || ignoredObjects.stream().anyMatch(ref -> ref.worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Invalid shape query");
            }
            if (!ignoredObjects.isEmpty()) {
                var first = ignoredObjects.getFirst();
                if (ignoredObjects.stream().anyMatch(ref -> differentWorlds(first, ref))) {
                    throw new IllegalArgumentException("Mixed query exclusion worlds");
                }
            }
        }
    }

    record QueryHit(ContactTarget target, Vec3 worldPoint, Vec3 worldNormal, double fraction) {
        public QueryHit {
            Objects.requireNonNull(target, "target");
            finite(worldPoint, "worldPoint");
            finite(worldNormal, "worldNormal");
            if (!Double.isFinite(fraction) || fraction < 0 || fraction > 1) {
                throw new IllegalArgumentException("Invalid hit fraction");
            }
        }
    }

    record QueryResult(long epoch, long terrainRevision, boolean complete, List<QueryHit> hits) {
        public QueryResult {
            requireEpoch(epoch);
            if (terrainRevision < 0) throw new IllegalArgumentException("Negative terrain revision");
            hits = List.copyOf(hits);
        }
    }

    record TerrainSection(String key, long revision, StructurePose worldPose, Geometry geometry) {
        public TerrainSection {
            requireText(key, "key");
            if (revision < 0) throw new IllegalArgumentException("Negative section revision");
            Objects.requireNonNull(worldPose, "worldPose");
            Objects.requireNonNull(geometry, "geometry");
        }
    }

    record CoverageAssignment(PhysicsObjectRef object, Set<String> requiredSections) {
        public CoverageAssignment {
            Objects.requireNonNull(object, "object");
            requiredSections = Set.copyOf(requiredSections);
            requiredSections.forEach(key -> requireText(key, "required section"));
            if (requiredSections.isEmpty())
                throw new IllegalArgumentException("Coverage must be explicit, including empty sections");
        }
    }

    record TerrainPublication(long epoch, UUID operationId, long expectedRevision, long revision,
                              List<TerrainSection> sections, List<CoverageAssignment> coverage) {
        public TerrainPublication {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            sections = List.copyOf(sections);
            coverage = List.copyOf(coverage);
            if (expectedRevision < 0 || revision <= expectedRevision
                    || sections.stream().map(TerrainSection::key).distinct().count() != sections.size()
                    || coverage.stream().anyMatch(item -> item.object().worldEpoch() != epoch)
                    || coverage.stream().map(item -> item.object().objectId()).distinct().count() != coverage.size()) {
                throw new IllegalArgumentException("Invalid terrain publication");
            }
            if (!coverage.isEmpty()) {
                var first = coverage.getFirst().object();
                if (coverage.stream().anyMatch(item -> differentWorlds(first, item.object()))) {
                    throw new IllegalArgumentException("Mixed terrain coverage worlds");
                }
            }
        }
    }

    record TerrainReceipt(long epoch, UUID operationId, long revision,
                          Set<PhysicsObjectRef> admitted, Set<PhysicsObjectRef> paused) {
        public TerrainReceipt {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            admitted = Set.copyOf(admitted);
            paused = Set.copyOf(paused);
            if (revision < 1 || !Collections.disjoint(admitted, paused)
                    || admitted.stream().anyMatch(ref -> ref.worldEpoch() != epoch)
                    || paused.stream().anyMatch(ref -> ref.worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Invalid coverage receipt");
            }
            var first = admitted.isEmpty() ? paused.stream().findFirst().orElse(null) : admitted.iterator().next();
            if (first != null && (admitted.stream().anyMatch(ref -> differentWorlds(first, ref))
                    || paused.stream().anyMatch(ref -> differentWorlds(first, ref)))) {
                throw new IllegalArgumentException("Mixed coverage receipt worlds");
            }
        }
    }

    record Impulse(PhysicsObjectRef target, Vec3 worldImpulse, Vec3 worldPoint) implements Command {
        public Impulse {
            Objects.requireNonNull(target, "target");
            finite(worldImpulse, "worldImpulse");
            finite(worldPoint, "worldPoint");
        }
    }

    record Velocity(PhysicsObjectRef target, Vec3 linear, Vec3 angular) implements Command {
        public Velocity {
            Objects.requireNonNull(target, "target");
            finite(linear, "linear");
            finite(angular, "angular");
        }
    }

    record Pause(PhysicsObjectRef target, boolean paused) implements Command {
        public Pause {
            Objects.requireNonNull(target, "target");
        }
    }

    record CommandBatch(long epoch, UUID operationId, List<Command> commands) {
        public CommandBatch {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            commands = List.copyOf(commands);
            if (commands.isEmpty()) throw new IllegalArgumentException("Command batch is empty");
            if (commands.stream().anyMatch(command -> command.target().worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Mixed world epochs in command batch");
            }
            var first = commands.getFirst().target();
            if (commands.stream().anyMatch(command -> differentWorlds(first, command.target()))) {
                throw new IllegalArgumentException("Mixed worlds in command batch");
            }
        }
    }

    record BatchReceipt(long epoch, UUID operationId, int appliedCommands) {
        public BatchReceipt {
            requireEpoch(epoch);
            Objects.requireNonNull(operationId, "operationId");
            if (appliedCommands < 0) throw new IllegalArgumentException("Negative command count");
        }
    }

    record SnapshotRequest(long epoch, List<PhysicsObjectRef> objects, int byteCapacity) {
        public SnapshotRequest {
            requireEpoch(epoch);
            objects = List.copyOf(objects);
            if (byteCapacity < 0 || objects.stream().anyMatch(ref -> ref.worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Invalid snapshot request");
            }
            if (!objects.isEmpty()) {
                var first = objects.getFirst();
                if (objects.stream().anyMatch(ref -> differentWorlds(first, ref))) {
                    throw new IllegalArgumentException("Mixed worlds in snapshot request");
                }
            }
        }
    }

    record RigidState(PhysicsObjectRef reference, StructurePose pose, Vec3 linearVelocity,
                      Vec3 angularVelocity, boolean sleeping, boolean coveragePaused) implements ObjectState {
        public RigidState {
            requireKind(reference, PhysicsObjectRef.Kind.RIGID);
            Objects.requireNonNull(pose, "pose");
            finite(linearVelocity, "linearVelocity");
            finite(angularVelocity, "angularVelocity");
        }
    }

    record ParticleState(PhysicsObjectRef reference, long topologyRevision, List<Vec3> positions,
                         List<Vec3> velocities, boolean sleeping, boolean coveragePaused) implements ObjectState {
        public ParticleState {
            Objects.requireNonNull(reference, "reference");
            if (reference.kind() == PhysicsObjectRef.Kind.RIGID || topologyRevision < 0) {
                throw new IllegalArgumentException("Particle state needs a soft or fluid object");
            }
            positions = List.copyOf(positions);
            velocities = List.copyOf(velocities);
            if (positions.size() != velocities.size()) throw new IllegalArgumentException("Particle counts differ");
            positions.forEach(value -> finite(value, "particle position"));
            velocities.forEach(value -> finite(value, "particle velocity"));
        }
    }

    record Snapshot(long epoch, long completedStep, List<ObjectState> states) {
        public Snapshot {
            requireEpoch(epoch);
            if (completedStep < 0) throw new IllegalArgumentException("Negative step");
            states = List.copyOf(states);
            if (states.stream().anyMatch(state -> state.reference().worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Mixed snapshot epochs");
            }
            if (!states.isEmpty()) {
                var first = states.getFirst().reference();
                if (states.stream().anyMatch(state -> differentWorlds(first, state.reference()))) {
                    throw new IllegalArgumentException("Mixed snapshot worlds");
                }
            }
        }
    }

    record ContactRequest(long epoch, long afterCursor, int capacity) {
        public ContactRequest {
            requireEpoch(epoch);
            if (afterCursor < 0 || capacity < 0) throw new IllegalArgumentException("Invalid contact request");
        }
    }

    record ObjectTarget(PhysicsObjectRef reference) implements ContactTarget {
        public ObjectTarget {
            Objects.requireNonNull(reference, "reference");
        }
    }

    record TerrainTarget(String sectionKey, long revision) implements ContactTarget {
        public TerrainTarget {
            requireText(sectionKey, "sectionKey");
            if (revision < 0) throw new IllegalArgumentException("Negative terrain revision");
        }
    }

    record Contact(long step, int substep, double timeFraction, boolean timeKnown,
                   PhysicsObjectRef source, ContactTarget target, Vec3 worldPoint,
                   Vec3 worldNormal, double approachSpeed, double normalImpulse) {
        public Contact {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(target, "target");
            finite(worldPoint, "worldPoint");
            finite(worldNormal, "worldNormal");
            if (step < 1 || substep < 0 || !Double.isFinite(timeFraction) || timeFraction < 0
                    || timeFraction > 1 || !Double.isFinite(approachSpeed) || approachSpeed < 0
                    || !Double.isFinite(normalImpulse) || normalImpulse < 0) {
                throw new IllegalArgumentException("Invalid contact fact");
            }
            if (target instanceof ObjectTarget(var targetReference) && differentWorlds(source, targetReference)) {
                throw new IllegalArgumentException("Contact cannot cross solver worlds");
            }
        }
    }

    record ContactBatch(long epoch, long nextCursor, boolean complete, long droppedRecords,
                        List<Contact> contacts) {
        public ContactBatch {
            requireEpoch(epoch);
            contacts = List.copyOf(contacts);
            if (nextCursor < 0 || droppedRecords < 0 || (complete && droppedRecords > 0)
                    || contacts.stream().anyMatch(contact -> contact.source().worldEpoch() != epoch)) {
                throw new IllegalArgumentException("Invalid contact interval");
            }
            if (!contacts.isEmpty()) {
                var first = contacts.getFirst().source();
                if (contacts.stream().anyMatch(contact -> differentWorlds(first, contact.source()))) {
                    throw new IllegalArgumentException("Mixed contact worlds");
                }
            }
        }
    }
}
