package com.sonrisa.identity.application;

/**
 * Sends the recovery link to the account owner. There is deliberately no implementation in the application: choosing an
 * e-mail provider is the owner's decision, and until a bean of this type exists the recovery stays off.
 *
 * <p>Implementations must only enqueue the message and return at once, so that the time of the answer does not reveal
 * whether the account exists. They receive the raw token and must never log it.
 */
public interface PasswordResetDelivery {

	void send(String email, String token);
}
