// The @minecraft/server-gametest surface.
//
// Bedrock's own test framework, which a pack imports to ship tests of its content. A pack registers
// its tests while its script loads; `/gametest run`, `runset` and `runall` build an area, hand the
// pack's function a Test object bound to it, and answer whoever typed the command.
//
// A test runs on the server tick. The body may finish in one tick or arrange its ending over many
// through a sequence, a delayed callback or a promise, so a run stays alive until it succeeds,
// fails, or spends its tick budget.

import { Player, world } from "@minecraft/server";

const bridge = globalThis.__mcaddon_bridge__;

// The helpers `@minecraft/server` shares: `list`, `unsupported`, `blockPosition` and `typeIdOf`. That
// module installs them on the global as it is evaluated, so each call reads them off it again.
function runtime() {
    return globalThis.__mcaddon_runtime__;
}

/** Bedrock's own ceiling on how long one test may take before it counts as failed. */
const DEFAULT_MAX_TICKS = 200;

export const GameTestErrorType = Object.freeze({
    Assert: "Assert",
    AssertAtPosition: "AssertAtPosition",
    ExecutionTimeout: "ExecutionTimeout",
    ExhaustedAttempts: "ExhaustedAttempts",
    FailConditionsMet: "FailConditionsMet",
    LevelStateModificationFailed: "LevelStateModificationFailed",
    MethodNotImplemented: "MethodNotImplemented",
    SimulatedPlayerOutOfBounds: "SimulatedPlayerOutOfBounds",
    Unknown: "Unknown",
    Waiting: "Waiting",
});

export const LookDuration = Object.freeze({
    Continuous: "Continuous",
    Instant: "Instant",
    UntilMove: "UntilMove",
});

/** The suites a test declares itself part of, which a pack reads while it registers. */
export class Tags {
    static suiteAll = "suite:all";
    static suiteDebug = "suite:debug";
    static suiteDefault = "suite:default";
    static suiteDisabled = "suite:disabled";
    static suiteNextUpdate = "suite:nextupdate";
}

/**
 * The charge a sculk catalyst is spreading, which Java keeps on the catalyst's own listener.
 *
 * Bedrock calls one parcel of charge a cursor. A cursor's position is counted from the test's own
 * corner, the way every other position a test is handed is, and an offset is counted from the
 * catalyst itself, which is what the offset in the name means.
 */
export class SculkSpreader {
    #dimensionId;
    #catalyst;
    #toRelative;

    constructor(dimensionId, catalyst, toRelative, maxCharge) {
        this.#dimensionId = dimensionId;
        this.#catalyst = catalyst;
        this.#toRelative = toRelative;
        this.maxCharge = maxCharge;
    }

    getNumberOfCursors() {
        return this.#cursors().length;
    }

    getTotalCharge() {
        return this.#cursors().reduce((total, cursor) => total + cursor.charge, 0);
    }

    getCursorPosition(index) {
        const cursor = this.#cursors()[index];
        return cursor === undefined ? undefined : this.#toRelative(cursor);
    }

    addCursorsWithOffset(offset, charge) {
        bridge.gametests.addSculkCharge(this.#dimensionId, this.#catalyst.x, this.#catalyst.y,
            this.#catalyst.z, offset.x, offset.y, offset.z, charge);
    }

    /** A catalyst that has gone since is spreading nothing, which is what an empty list says. */
    #cursors() {
        const answer = bridge.gametests.sculkSpreader(this.#dimensionId, this.#catalyst.x,
            this.#catalyst.y, this.#catalyst.z);
        return answer === null ? [] : JSON.parse(answer).cursors;
    }
}

export class GameTestError extends Error {
    constructor(message, type) {
        super(message);
        this.name = "GameTestError";
        this.type = type ?? GameTestErrorType.Assert;
        this.messageParameters = [];
        // Bedrock fills this with the arguments of the assertion that failed. The message carries
        // them here, so the property stands as the published optional one with nothing in it.
        this.context = undefined;
    }
}

function fail(message, type) {
    throw new GameTestError(message, type);
}

function describe(location) {
    return "(" + location.x + ", " + location.y + ", " + location.z + ")";
}

/** Everything one registration holds, which is the test itself and how Bedrock would run it. */
class Registration {
    constructor(className, testName, testFunction, awaited) {
        this.className = className;
        this.testName = testName;
        this.testFunction = testFunction;
        this.awaited = awaited;
        this.structureName = undefined;
        this.maxTicks = DEFAULT_MAX_TICKS;
        this.setupTicks = 0;
        this.padding = 0;
        this.batch = "default";
        this.tags = [];
        this.required = true;
    }

    get name() {
        return this.className + ":" + this.testName;
    }
}

const registered = [];

/**
 * What a pack chains onto a registration to describe how its test is run.
 *
 * Every method answers with the builder, so a chain of any length and order ends where it started.
 * The two that describe running a test more than once are kept and reported: a run here places one
 * structure and calls the function once.
 */
export class RegistrationBuilder {
    #entry;

    constructor(entry) {
        this.#entry = entry;
    }

    batch(batchName) {
        this.#entry.batch = batchName;
        return this;
    }

    maxAttempts(attemptCount) {
        if (attemptCount > 1) runtime().unsupported("GameTest.maxAttempts");
        return this;
    }

    maxTicks(tickCount) {
        this.#entry.maxTicks = tickCount;
        return this;
    }

    padding(paddingBlocks) {
        this.#entry.padding = paddingBlocks;
        return this;
    }

    required(isRequired) {
        this.#entry.required = isRequired !== false;
        return this;
    }

    requiredSuccessfulAttempts(attemptCount) {
        if (attemptCount > 1) runtime().unsupported("GameTest.requiredSuccessfulAttempts");
        return this;
    }

    /** The spelling an older pack chained, which names the same count. */
    requiredSuccesses(attemptCount) {
        return this.requiredSuccessfulAttempts(attemptCount);
    }

    rotateTest(rotate) {
        if (rotate === true) runtime().unsupported("GameTest.rotateTest");
        return this;
    }

    setupTicks(tickCount) {
        this.#entry.setupTicks = tickCount;
        return this;
    }

    /** Kept and reported: a run puts its structure beside whoever asked for it. */
    structureLocation(location) {
        runtime().unsupported("GameTest.structureLocation");
        return this;
    }

    structureName(structureName) {
        this.#entry.structureName = structureName;
        return this;
    }

    tag(tag) {
        this.#entry.tags.push(tag);
        return this;
    }
}

export function register(testClassName, testName, testFunction) {
    const entry = new Registration(testClassName, testName, testFunction, false);
    registered.push(entry);
    return new RegistrationBuilder(entry);
}

export function registerAsync(testClassName, testName, testFunction) {
    const entry = new Registration(testClassName, testName, testFunction, true);
    registered.push(entry);
    return new RegistrationBuilder(entry);
}

/**
 * A chain of steps a test advances one tick at a time.
 *
 * A step either passes control on within the same tick, as executing a callback does, or holds the
 * chain where it is until a delay runs out or a check stops throwing. A throw anywhere but in a
 * waiting step ends the chain and fails the test, which is what Bedrock does with one.
 */
export class GameTestSequence {
    #run;
    #steps = [];
    #index = 0;
    #since = 0;
    #stopped = false;

    constructor(run) {
        this.#run = run;
    }

    thenIdle(delayTicks) {
        return this.#add({ kind: "idle", ticks: delayTicks });
    }

    thenExecute(callback) {
        return this.#add({ kind: "execute", callback });
    }

    thenExecuteAfter(delayTicks, callback) {
        this.#add({ kind: "idle", ticks: delayTicks });
        return this.#add({ kind: "execute", callback });
    }

    thenExecuteFor(tickCount, callback) {
        return this.#add({ kind: "repeat", ticks: tickCount, callback });
    }

    thenWait(callback) {
        return this.#add({ kind: "wait", callback });
    }

    thenWaitAfter(delayTicks, callback) {
        this.#add({ kind: "idle", ticks: delayTicks });
        return this.#add({ kind: "wait", callback });
    }

    thenSucceed() {
        this.#add({ kind: "succeed" });
    }

    thenFail(errorMessage) {
        this.#add({ kind: "fail", message: errorMessage });
    }

    #add(step) {
        this.#steps.push(step);
        return this;
    }

    /** Advances as far as this tick allows, and answers nothing; the run reads its own state. */
    advance(elapsed) {
        while (!this.#stopped && this.#index < this.#steps.length) {
            if (!this.#step(this.#steps[this.#index], elapsed - this.#since)) return;
            this.#index++;
            this.#since = elapsed;
        }
    }

    /** True once the step is done with and the chain may move on to the next one. */
    #step(step, waited) {
        switch (step.kind) {
            case "idle":
                return waited >= (step.ticks ?? 0);
            case "execute":
                this.#stopped = !this.#run.call(step.callback);
                return !this.#stopped;
            case "repeat":
                this.#stopped = !this.#run.call(step.callback);
                return !this.#stopped && waited + 1 >= (step.ticks ?? 0);
            case "wait":
                return this.#run.attempt(step.callback);
            case "succeed":
                this.#stopped = true;
                this.#run.succeed();
                return false;
            case "fail":
                this.#stopped = true;
                this.#run.failWith(new GameTestError(step.message, GameTestErrorType.FailConditionsMet));
                return false;
        }
    }
}

/** One test being run, which owns the area it was given and the verdict it reaches. */
class TestRun {
    #settled = false;

    constructor(entry, placement) {
        this.entry = entry;
        this.runId = placement.runId;
        this.dimensionId = placement.dimension;
        this.origin = { x: placement.x, y: placement.y, z: placement.z };
        this.size = { x: placement.width, y: placement.height, z: placement.depth };
        this.elapsed = -Math.max(0, entry.setupTicks);
        this.sequences = [];
        this.delayed = [];
        this.started = false;
        this.simulatedPlayers = [];
        this.test = new Test(this);
    }

    get settled() {
        return this.#settled;
    }

    /** The test's own tick count, which starts at zero once the setup ticks are spent. */
    pump() {
        if (this.#settled) return;

        if (!this.started) {
            if (this.elapsed < 0) {
                this.elapsed++;
                return;
            }
            this.started = true;
            this.#begin();
            if (this.#settled) return;
        }

        this.#runDelayed();
        for (const sequence of this.sequences.slice()) {
            if (this.#settled) return;
            sequence.advance(this.elapsed);
        }

        if (!this.#settled && this.elapsed >= this.entry.maxTicks) {
            this.failWith(new GameTestError("Timed out after " + this.elapsed + " ticks",
                GameTestErrorType.ExecutionTimeout));
        }
        this.elapsed++;
    }

    #begin() {
        let answer;
        try {
            answer = this.entry.testFunction(this.test);
        } catch (error) {
            this.failWith(error);
            return;
        }

        if (this.entry.awaited) {
            Promise.resolve(answer).then(() => this.succeed(), error => this.failWith(error));
        }
    }

    #runDelayed() {
        const due = this.delayed.filter(entry => entry.at <= this.elapsed);
        this.delayed = this.delayed.filter(entry => entry.at > this.elapsed);
        for (const entry of due) {
            if (this.#settled) return;
            this.call(entry.callback);
        }
    }

    after(delayTicks, callback) {
        this.delayed.push({ at: this.elapsed + Math.max(0, delayTicks ?? 0), callback });
    }

    at(tick, callback) {
        this.delayed.push({ at: tick, callback });
    }

    startSequence() {
        const sequence = new GameTestSequence(this);
        this.sequences.push(sequence);
        return sequence;
    }

    /** Runs a callback, failing the test on a throw. True when it came back without one. */
    call(callback) {
        try {
            callback();
            return true;
        } catch (error) {
            this.failWith(error);
            return false;
        }
    }

    /**
     * Runs a check whose failed assertion only means "not yet", which is how a step waits.
     *
     * A test calling `fail` says so outright rather than describing a condition, so that one ends
     * the run instead of being tried again next tick.
     */
    attempt(callback) {
        try {
            callback();
            return true;
        } catch (error) {
            if (error instanceof GameTestError && error.type !== GameTestErrorType.FailConditionsMet) {
                return false;
            }
            this.failWith(error);
            return false;
        }
    }

    succeed() {
        this.#settle(true, "");
    }

    failWith(error) {
        this.#settle(false, error?.message ?? String(error));
    }

    abandon() {
        this.#settled = true;
        this.#dismiss();
    }

    #dismiss() {
        this.simulatedPlayers.forEach(player => player.disconnect());
        this.simulatedPlayers = [];
    }

    #settle(passed, message) {
        if (this.#settled) return;
        this.#settled = true;
        this.#dismiss();
        bridge.gametests.report(this.runId, passed, this.entry.name, message);
    }
}

/**
 * What a running test is handed.
 *
 * Every position a pack gives is relative to the structure's lower north-west corner, so each one is
 * moved into the world before it reaches the game, and everything the game answers with is moved
 * back before the pack sees it. Every assertion throws, which is how a Bedrock test fails.
 */
export class Test {
    #run;

    constructor(run) {
        this.#run = run;
    }

    // Placing and reading

    getDimension() {
        return world.getDimension(this.#run.dimensionId);
    }

    worldLocation(relativeLocation) {
        return {
            x: this.#run.origin.x + relativeLocation.x,
            y: this.#run.origin.y + relativeLocation.y,
            z: this.#run.origin.z + relativeLocation.z,
        };
    }

    worldBlockLocation(relativeBlockLocation) {
        return runtime().blockPosition(this.worldLocation(relativeBlockLocation));
    }

    relativeLocation(worldLocation) {
        return {
            x: worldLocation.x - this.#run.origin.x,
            y: worldLocation.y - this.#run.origin.y,
            z: worldLocation.z - this.#run.origin.z,
        };
    }

    relativeBlockLocation(worldBlockLocation) {
        return runtime().blockPosition(this.relativeLocation(worldBlockLocation));
    }

    getBlock(blockLocation) {
        return this.getDimension().getBlock(this.worldBlockLocation(blockLocation));
    }

    setBlockType(blockType, blockLocation) {
        const typeId = runtime().typeIdOf(blockType);
        this.getDimension().setBlockType(this.worldBlockLocation(blockLocation), typeId);
    }

    /** The spelling an older pack calls, which places the same block. */
    setBlock(blockType, blockLocation) {
        this.setBlockType(blockType, blockLocation);
    }

    setBlockPermutation(blockData, blockLocation) {
        this.getDimension().setBlockPermutation(this.worldBlockLocation(blockLocation), blockData);
    }

    destroyBlock(blockLocation, dropResources) {
        const at = this.worldBlockLocation(blockLocation);
        bridge.gametests.destroyBlock(this.#run.dimensionId, at.x, at.y, at.z, dropResources === true);
    }

    getFenceConnectivity(blockLocation) {
        const at = this.worldBlockLocation(blockLocation);
        const sides = JSON.parse(bridge.gametests.fenceConnectivity(this.#run.dimensionId, at.x, at.y, at.z));
        return new FenceConnectivity(sides);
    }

    getTestDirection() {
        return "south";
    }

    // A run places one structure the way the pack saved it, so neither of these turns anything.

    rotateDirection(direction) {
        return direction;
    }

    rotateVector(vector) {
        return vector;
    }

    // Assertions

    assert(condition, message) {
        if (!condition) fail(message);
    }

    assertBlockPresent(blockType, blockLocation, isPresent) {
        const typeId = runtime().typeIdOf(blockType);
        const wanted = this.getDimension().getBlock(this.worldBlockLocation(blockLocation));
        const present = wanted !== undefined
            && wanted.typeId === (bridge.blocks.canonicalId(typeId) ?? typeId);
        this.#expect(present, isPresent, typeId + " at " + describe(blockLocation),
            GameTestErrorType.AssertAtPosition);
    }

    assertBlockState(blockLocation, callback) {
        const block = this.getDimension().getBlock(this.worldBlockLocation(blockLocation));
        if (block === undefined || callback(block) !== true) {
            fail("Block at " + describe(blockLocation) + " is not in the expected state",
                GameTestErrorType.AssertAtPosition);
        }
    }

    assertIsWaterlogged(blockLocation, isWaterlogged) {
        const at = this.worldBlockLocation(blockLocation);
        this.#expect(bridge.blocks.isWaterlogged(this.#run.dimensionId, at.x, at.y, at.z), isWaterlogged,
            "waterlogging at " + describe(blockLocation), GameTestErrorType.AssertAtPosition);
    }

    assertRedstonePower(blockLocation, power) {
        const at = this.worldBlockLocation(blockLocation);
        const found = bridge.blocks.redstonePower(this.#run.dimensionId, at.x, at.y, at.z);
        if (found !== power) {
            fail("Redstone power at " + describe(blockLocation) + " is " + found + ", expected " + power,
                GameTestErrorType.AssertAtPosition);
        }
    }

    assertEntityPresent(entityTypeIdentifier, blockLocation, searchDistance, isPresent) {
        const found = this.#near(entityTypeIdentifier, blockLocation, searchDistance ?? 0).length > 0;
        this.#expect(found, isPresent, entityTypeIdentifier + " at " + describe(blockLocation),
            GameTestErrorType.AssertAtPosition);
    }

    /** The spelling an older pack calls for the absence of one. */
    assertEntityNotPresent(entityTypeIdentifier, blockLocation, searchDistance) {
        this.assertEntityPresent(entityTypeIdentifier, blockLocation, searchDistance, false);
    }

    assertEntityPresentInArea(entityTypeIdentifier, isPresent) {
        this.#expect(this.#inArea(entityTypeIdentifier).length > 0, isPresent,
            entityTypeIdentifier + " in the test area");
    }

    assertEntityNotPresentInArea(entityTypeIdentifier) {
        this.assertEntityPresentInArea(entityTypeIdentifier, false);
    }

    assertEntityInstancePresent(entity, blockLocation, isPresent) {
        const found = this.#near(entity.typeId, blockLocation, 0).includes(entity.id);
        this.#expect(found, isPresent, "that " + entity.typeId + " at " + describe(blockLocation),
            GameTestErrorType.AssertAtPosition);
    }

    assertEntityInstancePresentInArea(entity, isPresent) {
        this.#expect(this.#inArea(undefined).includes(entity.id), isPresent,
            "that " + entity.typeId + " in the test area");
    }

    assertEntityState(blockLocation, entityTypeIdentifier, callback) {
        const found = this.#near(entityTypeIdentifier, blockLocation, 0)
            .map(id => world.getEntity(id))
            .filter(entity => entity !== undefined);
        if (found.length === 0) {
            fail("No " + entityTypeIdentifier + " at " + describe(blockLocation),
                GameTestErrorType.AssertAtPosition);
        }
        if (!found.some(entity => callback(entity) === true)) {
            fail("No " + entityTypeIdentifier + " at " + describe(blockLocation) + " is in that state",
                GameTestErrorType.AssertAtPosition);
        }
    }

    assertEntityHasComponent(entityTypeIdentifier, componentIdentifier, blockLocation, hasComponent) {
        const found = this.#near(entityTypeIdentifier, blockLocation, 0)
            .some(id => world.getEntity(id)?.hasComponent(componentIdentifier) === true);
        this.#expect(found, hasComponent,
            entityTypeIdentifier + " with " + componentIdentifier + " at " + describe(blockLocation),
            GameTestErrorType.AssertAtPosition);
    }

    assertEntityTouching(entityTypeIdentifier, location, isTouching) {
        const at = this.worldLocation(location);
        const found = this.#inArea(entityTypeIdentifier)
            .some(id => bridge.gametests.touches(id, at.x, at.y, at.z));
        this.#expect(found, isTouching,
            entityTypeIdentifier + " touching " + describe(location), GameTestErrorType.AssertAtPosition);
    }

    assertContainerContains(itemStack, blockLocation) {
        const container = this.#container(blockLocation);
        const slots = [...Array(container.size).keys()]
            .map(slot => container.getItem(slot))
            .filter(item => item !== undefined);
        if (!slots.some(item => item.typeId === itemStack.typeId && item.amount >= itemStack.amount)) {
            fail("The container at " + describe(blockLocation) + " holds no " + itemStack.typeId,
                GameTestErrorType.AssertAtPosition);
        }
    }

    assertContainerEmpty(blockLocation) {
        const container = this.#container(blockLocation);
        if (container.emptySlotsCount !== container.size) {
            fail("The container at " + describe(blockLocation) + " is not empty",
                GameTestErrorType.AssertAtPosition);
        }
    }

    assertItemEntityPresent(itemType, blockLocation, searchDistance, isPresent) {
        const found = this.#items(itemType, blockLocation, searchDistance ?? 0).length > 0;
        this.#expect(found, isPresent,
            runtime().typeIdOf(itemType) + " dropped at " + describe(blockLocation),
            GameTestErrorType.AssertAtPosition);
    }

    assertItemEntityCountIs(itemType, blockLocation, searchDistance, count) {
        const found = this.#items(itemType, blockLocation, searchDistance)
            .reduce((total, dropped) => total + dropped.amount, 0);
        if (found !== count) {
            fail("Found " + found + " " + runtime().typeIdOf(itemType) + " at " + describe(blockLocation)
                + ", expected " + count, GameTestErrorType.AssertAtPosition);
        }
    }

    fail(errorMessage) {
        fail(errorMessage, GameTestErrorType.FailConditionsMet);
    }

    /** Fails once the callback stops throwing, which is the inverse of waiting for one to pass. */
    failIf(callback) {
        this.#run.startSequence().thenWait(callback).thenFail("Fail conditions met");
    }

    // Entities

    spawn(entityTypeIdentifier, blockLocation) {
        return this.spawnAtLocation(entityTypeIdentifier, centre(blockLocation));
    }

    spawnAtLocation(entityTypeIdentifier, location) {
        return this.getDimension().spawnEntity(entityTypeIdentifier, this.worldLocation(location));
    }

    spawnWithoutBehaviors(entityTypeIdentifier, blockLocation) {
        return this.spawnWithoutBehaviorsAtLocation(entityTypeIdentifier, centre(blockLocation));
    }

    spawnWithoutBehaviorsAtLocation(entityTypeIdentifier, location) {
        const at = this.worldLocation(location);
        const id = bridge.gametests.spawnWithoutAi(this.#run.dimensionId, entityTypeIdentifier,
            at.x, at.y, at.z);
        if (id === null) fail("Could not spawn " + entityTypeIdentifier);
        return world.getEntity(id);
    }

    spawnItem(itemStack, location) {
        return this.getDimension().spawnItem(itemStack, this.worldLocation(location));
    }

    killAllEntities() {
        bridge.gametests.killEntitiesIn(this.#run.dimensionId, ...this.#areaBox());
    }

    // Flow

    succeed() {
        this.#run.succeed();
    }

    /** Checked where it is written, so a check that is not met yet is the test failing. */
    succeedIf(callback) {
        if (this.#run.call(callback)) this.#run.succeed();
    }

    succeedWhen(callback) {
        this.#run.startSequence().thenWait(callback).thenSucceed();
    }

    succeedOnTick(tick) {
        this.#run.at(tick, () => this.#run.succeed());
    }

    succeedOnTickWhen(tick, callback) {
        this.#run.at(tick, () => {
            callback();
            this.#run.succeed();
        });
    }

    succeedWhenBlockPresent(blockType, blockLocation, isPresent) {
        this.succeedWhen(() => this.assertBlockPresent(blockType, blockLocation, isPresent));
    }

    succeedWhenEntityPresent(entityTypeIdentifier, blockLocation, isPresent) {
        this.succeedWhen(() => this.assertEntityPresent(entityTypeIdentifier, blockLocation, 0, isPresent));
    }

    succeedWhenEntityHasComponent(entityTypeIdentifier, componentIdentifier, blockLocation, hasComponent) {
        this.succeedWhen(() => this.assertEntityHasComponent(entityTypeIdentifier, componentIdentifier,
            blockLocation, hasComponent));
    }

    runAtTickTime(tick, callback) {
        this.#run.at(tick, callback);
    }

    runAfterDelay(delayTicks, callback) {
        this.#run.after(delayTicks, callback);
    }

    startSequence() {
        return this.#run.startSequence();
    }

    idle(tickDelay) {
        return new Promise(resolve => this.#run.after(tickDelay, resolve));
    }

    until(callback) {
        return new Promise(resolve => this.#run.startSequence().thenWait(callback).thenExecute(resolve));
    }

    print(text) {
        bridge.gametests.print(this.#run.runId, text);
    }

    // The world around the test

    setTntFuse(entity, fuseLength) {
        if (!bridge.gametests.setTntFuse(entity.id, fuseLength)) {
            fail("That entity is not primed TNT");
        }
    }

    pressButton(blockLocation) {
        const at = this.worldBlockLocation(blockLocation);
        bridge.gametests.pressButton(this.#run.dimensionId, at.x, at.y, at.z);
    }

    pullLever(blockLocation) {
        const at = this.worldBlockLocation(blockLocation);
        bridge.gametests.pullLever(this.#run.dimensionId, at.x, at.y, at.z);
    }

    /** A block of redstone for the given span, which is how Bedrock powers one position briefly. */
    pulseRedstone(blockLocation, duration) {
        this.setBlockType("minecraft:redstone_block", blockLocation);
        this.#run.after(duration, () => this.setBlockType("minecraft:air", blockLocation));
    }

    setFluidContainer(location, type) {
        const at = this.worldBlockLocation(location);
        bridge.gametests.setFluidContainer(this.#run.dimensionId, at.x, at.y, at.z, type);
    }

    triggerInternalBlockEvent(blockLocation, event, eventParameters) {
        const at = this.worldBlockLocation(blockLocation);
        bridge.gametests.triggerBlockEvent(this.#run.dimensionId, at.x, at.y, at.z,
            Number(event), Number(eventParameters?.[0] ?? 0));
    }

    // What this mod has no counterpart for. Each reports itself so a pack is told rather than left
    // watching a test that never moves.

    /** The player leaves when the test ends, as Bedrock's does. */
    spawnSimulatedPlayer(blockLocation, name, gameMode) {
        const at = this.worldBlockLocation(blockLocation);
        const id = bridge.simulatedPlayers.spawn(this.#run.dimensionId, at.x + 0.5, at.y, at.z + 0.5,
            name ?? "Simulated Player", String(gameMode ?? "Survival"));
        if (id === null) throw new GameTestError("Could not spawn a simulated player", GameTestErrorType.Unknown);
        const player = new SimulatedPlayer(id, this);
        runtime().rememberEntity(player);
        this.#run.simulatedPlayers.push(player);
        return player;
    }

    removeSimulatedPlayer(simulatedPlayer) {
        simulatedPlayer.disconnect();
    }

    assertCanReachLocation(mob, blockLocation, canReach) {
        runtime().unsupported("Test.assertCanReachLocation");
    }

    assertEntityHasArmor(entityTypeIdentifier, armorSlot, armorName, armorData, blockLocation, hasArmor) {
        runtime().unsupported("Test.assertEntityHasArmor");
    }

    getSculkSpreader(blockLocation) {
        const at = this.worldBlockLocation(blockLocation);
        const answer = bridge.gametests.sculkSpreader(this.#run.dimensionId, at.x, at.y, at.z);
        if (answer === null) return undefined;

        return new SculkSpreader(this.#run.dimensionId, at,
            cursor => this.relativeBlockLocation(cursor), JSON.parse(answer).maxCharge);
    }

    spreadFromFaceTowardDirection(blockLocation, fromFace, direction) {
        runtime().unsupported("Test.spreadFromFaceTowardDirection");
    }

    onPlayerJump(mob, jumpAmount) {
        runtime().unsupported("Test.onPlayerJump");
    }

    walkTo(mob, blockLocation, speedModifier) {
        runtime().unsupported("Test.walkTo");
    }

    walkToLocation(mob, location, speedModifier) {
        runtime().unsupported("Test.walkToLocation");
    }

    // Shared shapes

    /** Raises the failure an assertion's expectation and its answer disagree on. */
    #expect(found, wanted, what, type) {
        if (found === (wanted !== false)) return;
        fail((wanted === false ? "Found " : "Did not find ") + what, type);
    }

    #container(blockLocation) {
        const block = this.getBlock(blockLocation);
        const container = block?.getComponent("minecraft:inventory")?.container;
        if (container === undefined) {
            fail("There is no container at " + describe(blockLocation), GameTestErrorType.AssertAtPosition);
        }
        return container;
    }

    /**
     * The corners of a box around a block position, as the six numbers a bridge call takes.
     *
     * The far corner is one past the block, because the bridge reads a box as the span between two
     * points and a block fills the space between its own position and the next.
     */
    #box(blockLocation, searchDistance) {
        const at = this.worldBlockLocation(blockLocation);
        const reach = Math.max(searchDistance ?? 0, 0);
        return [at.x - reach, at.y - reach, at.z - reach,
            at.x + reach + 1, at.y + reach + 1, at.z + reach + 1];
    }

    /** The same six numbers for the whole area the test was given. */
    #areaBox() {
        const from = this.#run.origin;
        const to = this.#run.size;
        return [from.x, from.y, from.z, from.x + to.x, from.y + to.y, from.z + to.z];
    }

    /** The ids of one type of entity within a radius of a position the pack gave in test space. */
    #near(entityTypeIdentifier, blockLocation, searchDistance) {
        return runtime().list(bridge.gametests.entitiesIn(this.#run.dimensionId,
            ...this.#box(blockLocation, searchDistance), entityTypeIdentifier ?? null));
    }

    #inArea(entityTypeIdentifier) {
        return runtime().list(bridge.gametests.entitiesIn(this.#run.dimensionId, ...this.#areaBox(),
            entityTypeIdentifier ?? null));
    }

    /** The dropped stacks of one kind, each as the id and the count the pack asserts against. */
    #items(itemType, blockLocation, searchDistance) {
        return JSON.parse(bridge.gametests.itemEntitiesIn(this.#run.dimensionId,
            ...this.#box(blockLocation, searchDistance), runtime().typeIdOf(itemType)));
    }
}

function centre(blockLocation) {
    return { x: blockLocation.x + 0.5, y: blockLocation.y, z: blockLocation.z + 0.5 };
}

export class FenceConnectivity {
    constructor(sides) {
        this.north = sides.north === true;
        this.east = sides.east === true;
        this.south = sides.south === true;
        this.west = sides.west === true;
    }
}

/** The path a navigation planned, as block locations relative to the test. */
export class NavigationResult {
    #path;

    constructor(isFullPath, path) {
        this.isFullPath = isFullPath === true;
        this.#path = path ?? [];
    }

    getPath() {
        return this.#path.map(location => ({ ...location }));
    }
}

/** Java's face numbers, which `Direction.from3DDataValue` reads, in the order Bedrock's names take. */
const FACES = Object.freeze(["Down", "Up", "North", "South", "West", "East"]);

function faceOf(direction) {
    return Math.max(0, FACES.indexOf(direction ?? "Up"));
}

/**
 * A player the game drives for a test: a server player with no client, which the server moves every
 * tick by what the test last asked of it. Every location is relative to the test, as in `Test`.
 */
export class SimulatedPlayer extends Player {
    #test;

    constructor(id, test) {
        super(id);
        this.#test = test;
    }

    #at(blockLocation) {
        return this.#test.worldBlockLocation(blockLocation);
    }

    get headRotation() {
        const [x, y] = bridge.simulatedPlayers.headRotation(this.id);
        return { x, y };
    }

    get isSprinting() {
        return super.isSprinting;
    }

    set isSprinting(sprinting) {
        bridge.simulatedPlayers.setSprinting(this.id, sprinting === true);
    }

    attack() {
        return bridge.simulatedPlayers.attack(this.id);
    }

    attackEntity(entity) {
        return bridge.simulatedPlayers.attackEntity(this.id, entity.id);
    }

    breakBlock(blockLocation, direction) {
        const at = this.#at(blockLocation);
        return bridge.simulatedPlayers.breakBlock(this.id, at.x, at.y, at.z, faceOf(direction));
    }

    stopBreakingBlock() {
        bridge.simulatedPlayers.stopBreaking(this.id);
    }

    chat(message) {
        bridge.simulatedPlayers.chat(this.id, String(message));
    }

    disconnect() {
        bridge.simulatedPlayers.remove(this.id);
    }

    dropSelectedItem() {
        return bridge.simulatedPlayers.dropSelected(this.id);
    }

    fly() {
        bridge.simulatedPlayers.setFlying(this.id, true);
    }

    stopFlying() {
        bridge.simulatedPlayers.setFlying(this.id, false);
    }

    glide() {
        return bridge.simulatedPlayers.glide(this.id);
    }

    stopGliding() {
        bridge.simulatedPlayers.stopGliding(this.id);
    }

    swim() {
        bridge.simulatedPlayers.setSwimming(this.id, true);
    }

    stopSwimming() {
        bridge.simulatedPlayers.setSwimming(this.id, false);
    }

    giveItem(itemStack, selectSlot) {
        const container = this.getComponent("minecraft:inventory").container;
        const free = container.firstEmptySlot();
        if (free === undefined) return false;
        container.setItem(free, itemStack);
        if (selectSlot === true) bridge.simulatedPlayers.selectSlot(this.id, free);
        return true;
    }

    setItem(itemStack, slot, selectSlot) {
        this.getComponent("minecraft:inventory").container.setItem(slot, itemStack);
        if (selectSlot === true) bridge.simulatedPlayers.selectSlot(this.id, slot);
        return true;
    }

    interact() {
        return bridge.simulatedPlayers.interact(this.id);
    }

    interactWithBlock(blockLocation, direction) {
        const at = this.#at(blockLocation);
        return bridge.simulatedPlayers.interactWithBlock(this.id, at.x, at.y, at.z, faceOf(direction));
    }

    interactWithEntity(entity) {
        return bridge.simulatedPlayers.interactWithEntity(this.id, entity.id);
    }

    stopInteracting() {
        bridge.simulatedPlayers.stopUsingItem(this.id);
    }

    jump() {
        return bridge.simulatedPlayers.jump(this.id);
    }

    lookAtBlock(blockLocation, duration) {
        const at = this.#at(blockLocation);
        bridge.simulatedPlayers.lookAt(this.id, at.x + 0.5, at.y + 0.5, at.z + 0.5, duration ?? LookDuration.Instant);
    }

    lookAtEntity(entity, duration) {
        bridge.simulatedPlayers.lookAtEntity(this.id, entity.id, duration ?? LookDuration.Instant);
    }

    lookAtLocation(location, duration) {
        const at = this.#test.worldLocation(location);
        bridge.simulatedPlayers.lookAt(this.id, at.x, at.y, at.z, duration ?? LookDuration.Instant);
    }

    move(westEast, northSouth, speed) {
        bridge.simulatedPlayers.walk(this.id, westEast, northSouth, speed ?? 1);
    }

    moveRelative(leftRight, backwardForward, speed) {
        bridge.simulatedPlayers.walkRelative(this.id, leftRight, backwardForward, speed ?? 1);
    }

    moveToBlock(blockLocation, options) {
        const at = this.#at(blockLocation);
        bridge.simulatedPlayers.walkTo(this.id, at.x + 0.5, at.y, at.z + 0.5, options?.speed ?? 1,
            options?.faceTarget !== false);
    }

    moveToLocation(location, options) {
        const at = this.#test.worldLocation(location);
        bridge.simulatedPlayers.walkTo(this.id, at.x, at.y, at.z, options?.speed ?? 1, options?.faceTarget !== false);
    }

    stopMoving() {
        bridge.simulatedPlayers.stopMoving(this.id);
    }

    respawn() {
        return bridge.simulatedPlayers.respawn(this.id);
    }

    rotateBody(angleInDegrees) {
        bridge.simulatedPlayers.turnBody(this.id, angleInDegrees, true);
    }

    setBodyRotation(angleInDegrees) {
        bridge.simulatedPlayers.turnBody(this.id, angleInDegrees, false);
    }

    stopUsingItem() {
        const held = this.getComponent("minecraft:equippable")?.getEquipment("Mainhand");
        bridge.simulatedPlayers.stopUsingItem(this.id);
        return held;
    }

    useItem(itemStack) {
        return bridge.simulatedPlayers.useItem(this.id, runtime().itemJson(itemStack));
    }

    useItemInSlot(slot) {
        return bridge.simulatedPlayers.useItemInSlot(this.id, slot);
    }

    useItemOnBlock(itemStack, blockLocation, direction, faceLocation) {
        const at = this.#at(blockLocation);
        return bridge.simulatedPlayers.useItemOnBlock(this.id, runtime().itemJson(itemStack), at.x, at.y, at.z,
            faceOf(direction), faceLocation === undefined ? null : [faceLocation.x, faceLocation.y, faceLocation.z]);
    }

    useItemInSlotOnBlock(slot, blockLocation, direction, faceLocation) {
        const at = this.#at(blockLocation);
        return bridge.simulatedPlayers.useItemInSlotOnBlock(this.id, slot, at.x, at.y, at.z, faceOf(direction),
            faceLocation === undefined ? null : [faceLocation.x, faceLocation.y, faceLocation.z]);
    }

    navigateToBlock(blockLocation, speed) {
        const at = this.#at(blockLocation);
        return this.#navigation(bridge.simulatedPlayers.navigateTo(this.id, at.x + 0.5, at.y, at.z + 0.5, speed ?? 1));
    }

    navigateToEntity(entity, speed) {
        return this.#navigation(bridge.simulatedPlayers.navigateToEntity(this.id, entity.id, speed ?? 1));
    }

    navigateToLocation(location, speed) {
        const at = this.#test.worldLocation(location);
        return this.#navigation(bridge.simulatedPlayers.navigateTo(this.id, at.x, at.y, at.z, speed ?? 1));
    }

    navigateToLocations(locations, speed) {
        const spots = [];
        for (const location of locations ?? []) {
            const at = this.#test.worldLocation(location);
            spots.push(at.x, at.y, at.z);
        }
        bridge.simulatedPlayers.navigateRoute(this.id, spots, speed ?? 1);
    }

    #navigation(answer) {
        const planned = JSON.parse(answer);
        return new NavigationResult(planned.full,
            planned.path.map(([x, y, z]) => this.#test.relativeBlockLocation({ x, y, z })));
    }

    // Bedrock's build mode places a row of blocks as the player walks, which Java has no counterpart
    // for.

    startBuild() {
        runtime().unsupported("SimulatedPlayer.startBuild");
    }

    stopBuild() {
        runtime().unsupported("SimulatedPlayer.stopBuild");
    }
}

/**
 * What Java calls into. Kept off the module exports so a pack cannot reach it through an import.
 *
 * The hook is installed when the module is evaluated, which only happens once a pack imports it, so
 * its absence is how the game knows no pack ships tests.
 */
const running = new Map();

globalThis.__mcaddon_gametests__ = {
    list() {
        return JSON.stringify(registered.map(entry => ({
            name: entry.name,
            testName: entry.testName,
            structureName: entry.structureName ?? "",
            padding: entry.padding,
            tags: entry.tags,
        })));
    },

    start(index, placementJson) {
        const entry = registered[index];
        if (entry === undefined) return;

        const placement = JSON.parse(placementJson);
        running.set(placement.runId, new TestRun(entry, placement));
    },

    stop() {
        running.forEach(run => run.abandon());
        running.clear();
    },

    pump() {
        for (const [runId, run] of [...running]) {
            run.pump();
            if (run.settled) running.delete(runId);
            if (bridge.outOfBudget()) return;
        }
    },
};
