package org.academy.api.common.network;

/**
 * Opts a serverbound Misaka packet into the vanilla player's input queue. Use for gestures
 * that must observe preceding movement, rotation or slot changes before server-side picking.
 * All packets of the gesture, including release and cancellation, must use the same queue.
 */
public interface OrderedPlayerInput {}
