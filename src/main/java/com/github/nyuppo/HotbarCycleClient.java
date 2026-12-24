package com.github.nyuppo;

import com.github.nyuppo.compat.Clicker;
import com.github.nyuppo.compat.IPNClicker;
import com.github.nyuppo.compat.VanillaClicker;
import com.github.nyuppo.config.ClothConfigHotbarCycleConfig;
import com.github.nyuppo.config.DefaultHotbarCycleConfig;
import com.github.nyuppo.config.HotbarCycleConfig;
import me.shedaniel.autoconfig.AutoConfig;
import me.shedaniel.autoconfig.serializer.GsonConfigSerializer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class HotbarCycleClient
implements ClientModInitializer
{
	static public final Logger LOGGER = LoggerFactory.getLogger("hotbarcycle");

	static private final KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("hotbarcycle", "keybinds"));
	static private final KeyBinding keybindCycleSingle        = CreateKeybind("key.hotbarcycle.single_cycle",         InputUtil.GLFW_KEY_J           );
	static private final KeyBinding keybindCycleSingleReverse = CreateKeybind("key.hotbarcycle.single_cycle_reverse", InputUtil.UNKNOWN_KEY.getCode());
	static private final KeyBinding keybindCycleWhole         = CreateKeybind("key.hotbarcycle.cycle",                InputUtil.GLFW_KEY_H           );
	static private final KeyBinding keybindCycleWholeReverse  = CreateKeybind("key.hotbarcycle.cycle_reverse",        InputUtil.UNKNOWN_KEY.getCode());

	static private final HotbarCycleConfig CONFIG = CreateConfig();

	static private final Clicker clicker = createClicker();


	static public HotbarCycleConfig getConfig() {
		return CONFIG;
	}

	static public KeyBinding getCycleKeyBinding() {
		return keybindCycleWhole;
	}

	static public KeyBinding getSingleCycleKeyBinding() {
		return keybindCycleSingle;
	}

	static private KeyBinding CreateKeybind(String name, int defaultKey){
		return KeyBindingHelper.registerKeyBinding(new KeyBinding(
			name,
			InputUtil.Type.KEYSYM,
			defaultKey,
			category
		));
	}

	static private HotbarCycleConfig CreateConfig() {
		if (FabricLoader.getInstance().isModLoaded("cloth-config")) {
			return AutoConfig.register(ClothConfigHotbarCycleConfig.class, GsonConfigSerializer::new).getConfig();
		} else {
			return new DefaultHotbarCycleConfig();
		}
	}

	static private Clicker createClicker() {
		if (FabricLoader.getInstance().isModLoaded("inventoryprofilesnext")) {
			LOGGER.info("Inventory Profiles Next was found, switching to compatible clicker!");
			return new IPNClicker();
		}

		return new VanillaClicker();
	}

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player != null && client.player.getInventory() != null && !CONFIG.getHoldAndScroll()) {
				TickSingleSlotClick(client, +1, keybindCycleSingle);
				TickSingleSlotClick(client, -1, keybindCycleSingleReverse);
				TickWholeRowClick  (client, +1, keybindCycleWhole);
				TickWholeRowClick  (client, -1, keybindCycleWholeReverse);
			}
		});
	}

	static private void TickWholeRowClick(MinecraftClient client, int buttonDirection, KeyBinding button){
		int amount = 0;
		while (button.wasPressed())
			++amount;

		amount *= buttonDirection * CONFIG.getCycleDirection();
		if (amount != 0)
			shiftRows(client, amount);
	}

	static private void TickSingleSlotClick(MinecraftClient client, int buttonDirection, KeyBinding button){
		int amount = 0;
		while (button.wasPressed())
			++amount;

		amount *= buttonDirection * CONFIG.getCycleDirection();
		if (amount != 0)
			shiftSingle(client, client.player.getInventory().getSelectedSlot(), amount);
	}


/******************************************************************************/

	public enum Direction {
		UP,
		DOWN;

		public Direction reverse(final boolean reversed) {
			return switch (this) {
				case UP -> !reversed ? UP : DOWN;
				case DOWN -> !reversed ? DOWN : UP;
			};
		}
	}

	public static void shiftRows(MinecraftClient client, int amount) {
		shift(client, amount, (dstY) -> {
			for (int x=0; x<9; ++x){
				if (isColumnEnabled(x))
					clicker.swap(client, (dstY * 9) + x, x);
			}
		});
	}

	public static void shiftSingle(MinecraftClient client, int x, int amount) {
		shift(client, amount, (dstY) -> {
			clicker.swap(client, (dstY * 9) + x, x);
		});
	}

	public static void shift(MinecraftClient client, int amount, Consumer<Integer> swapper) {
		if (client.interactionManager == null || client.player == null) {
			return;
		}

		int[] swapMap = SwapMap.CycleAllRows(amount);

		ProcessBuffer(client, swapMap, swapper);
		// Checks that  each slot  contain  the intended stack. If not, send the
		// stack to the buffer and start processing it again.
		for (int y=1; y<4; ++y)
			if  (swapMap[y] != y){
			swapper.accept(y);
			swapMap[0] = swapMap[y];
			swapMap[y] = 0;
			ProcessBuffer(client, swapMap, swapper);
		}

		if (CONFIG.getPlaySound()) {
			client.player.getEntityWorld().playSoundClient(SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.MASTER, 0.5f, 1.5f);
		}
	}

	/**
	* Sends  the item stack  in the buffer slot  to its  destination, until the
	* buffer itself contains its intended item stack.
	*/
	private static void ProcessBuffer(MinecraftClient client, int[] swapMap, Consumer<Integer> swapper){
		while (swapMap[0] != 0){
			int dstY = swapMap[0];

			if (swapMap[dstY] == dstY)
				throw new RuntimeException("Bad swap-map, multiple stacks go to the same slot.");

			swapper.accept(dstY);
			swapMap[0] = swapMap[dstY];
			swapMap[dstY] = dstY;
		}
	}

	public static boolean isColumnEnabled(int columnIndex) {
		return switch (columnIndex) {
			case 0 -> CONFIG.getEnableColumn0();
			case 1 -> CONFIG.getEnableColumn1();
			case 2 -> CONFIG.getEnableColumn2();
			case 3 -> CONFIG.getEnableColumn3();
			case 4 -> CONFIG.getEnableColumn4();
			case 5 -> CONFIG.getEnableColumn5();
			case 6 -> CONFIG.getEnableColumn6();
			case 7 -> CONFIG.getEnableColumn7();
			case 8 -> CONFIG.getEnableColumn8();
			default -> false;
		};
	}

	public static boolean isRowEnabled(int y) {
		return switch (y){
			// The mix-up is intentional; Row 1 (bottom) in the config is the 
			// last row (y=3) in the slot array.
			case 1 -> CONFIG.getEnableRow3();
			case 2 -> CONFIG.getEnableRow2();
			case 3 -> CONFIG.getEnableRow1();
			case 0 -> true;
			default -> false;
		};
	}
}
