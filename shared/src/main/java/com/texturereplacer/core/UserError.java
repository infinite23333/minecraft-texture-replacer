package com.texturereplacer.core;

/** A failure meant to be shown to the player as a localized status message. */
public final class UserError extends RuntimeException {
	private final String translationKey;
	private final Object[] args;

	public UserError(String translationKey, Object... args) {
		super(translationKey);
		this.translationKey = translationKey;
		this.args = args;
	}

	public String translationKey() {
		return translationKey;
	}

	public Object[] args() {
		return args;
	}
}