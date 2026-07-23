package com.blob.blobcraft.client.discord.jna;

import com.sun.jna.Pointer;
import com.sun.jna.Structure;

/**
 * Maps {@code Discord_String} from {@code cdiscord.h}: {@code { uint8_t* ptr; size_t size; }}.
 * <p>
 * Base class must NOT implement {@link ByValue} — only the nested types do.
 * Otherwise JNA can pass out-params by value and the native side crashes with
 * {@code Invalid memory access}.
 */
@Structure.FieldOrder({"ptr", "size"})
public class DiscordString extends Structure {
	public Pointer ptr;
	public long size;

	public DiscordString() {
		super();
	}

	public static class ByValue extends DiscordString implements Structure.ByValue {
		public ByValue() {
			super();
		}

		public ByValue(Pointer ptr, long size) {
			this.ptr = ptr;
			this.size = size;
			write();
		}
	}

	public static class ByReference extends DiscordString implements Structure.ByReference {
		public ByReference() {
			super();
		}
	}
}
