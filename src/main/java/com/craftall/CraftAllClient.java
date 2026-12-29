package com.craftall;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.Optional;

public class CraftAllClient {
    private static final WidgetSprites CRAFT_ALL_SPRITES = new WidgetSprites(
            ResourceLocation.fromNamespaceAndPath(CraftAllMod.MODID, "craft_all"),
            ResourceLocation.fromNamespaceAndPath(CraftAllMod.MODID, "craft_all_disabled"),
            ResourceLocation.fromNamespaceAndPath(CraftAllMod.MODID, "craft_all_highlighted")
    );

    private static final int BUTTON_WIDTH = 20;
    private static final int BUTTON_HEIGHT = 18;
    private static final int MAX_BATCHES = 36;

    private static ImageButton activeButton;
    private static AbstractContainerScreen<?> activeScreen;
    private static PendingCraftTask pendingTask;

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof CraftingScreen) && !(screen instanceof InventoryScreen)) {
            activeButton = null;
            activeScreen = null;
            return;
        }

        AbstractContainerScreen<?> containerScreen = (AbstractContainerScreen<?>) screen;
        int[] pos = getButtonPosition(containerScreen);

        ImageButton button = new ImageButton(
                pos[0], pos[1],
                BUTTON_WIDTH, BUTTON_HEIGHT,
                CRAFT_ALL_SPRITES,
                btn -> onCraftAllClicked(containerScreen),
                Component.translatable("gui.craftall.craft_all")
        );
        button.setTooltip(Tooltip.create(Component.translatable("gui.craftall.craft_all.tooltip")));
        button.active = hasCraftableOutput(containerScreen.getMenu());

        event.addListener(button);
        activeButton = button;
        activeScreen = containerScreen;
    }

    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        if (activeButton == null || activeScreen == null || event.getScreen() != activeScreen) {
            return;
        }

        // Keep button aligned when the Recipe Book opens or closes (which shifts guiLeft)
        int[] pos = getButtonPosition(activeScreen);
        activeButton.setPosition(pos[0], pos[1]);
        activeButton.active = hasCraftableOutput(activeScreen.getMenu());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (pendingTask == null) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.gameMode == null || mc.level == null) {
            pendingTask = null;
            return;
        }

        AbstractContainerMenu menu = player.containerMenu;
        if (menu.containerId != pendingTask.containerId) {
            pendingTask = null;
            return;
        }

        if (pendingTask.waitTicks > 0) {
            pendingTask.waitTicks--;
            return;
        }

        if (pendingTask.waitingForCraftResult) {
            if (!hasCraftableOutput(menu)) {
                // Server did not refill the grid (out of ingredients or inventory full)
                pendingTask = null;
                return;
            }
            mc.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, player);
            pendingTask.waitingForCraftResult = false;
            pendingTask.batchesRemaining--;
            pendingTask.waitTicks = 1;
            if (pendingTask.batchesRemaining <= 0) {
                pendingTask = null;
            }
            return;
        }

        // Request server to fill the crafting grid with as many of the recipe as possible
        mc.gameMode.handlePlaceRecipe(menu.containerId, pendingTask.recipe, true);
        pendingTask.waitingForCraftResult = true;
        pendingTask.waitTicks = 1;
    }

    private static void onCraftAllClicked(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.gameMode == null || mc.level == null) {
            return;
        }

        AbstractContainerMenu menu = screen.getMenu();
        if (!hasCraftableOutput(menu)) {
            return;
        }

        // Look up the current recipe before clearing the grid with QUICK_MOVE
        Optional<RecipeHolder<CraftingRecipe>> currentRecipe = findCurrentRecipe(mc, menu);

        // Craft everything currently in the crafting grid
        mc.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, player);

        // If we matched a recipe, continue pulling remaining ingredients from inventory
        if (currentRecipe.isPresent() && menu instanceof RecipeBookMenu<?, ?>) {
            pendingTask = new PendingCraftTask(menu.containerId, currentRecipe.get(), MAX_BATCHES - 1);
        }
    }

    private static Optional<RecipeHolder<CraftingRecipe>> findCurrentRecipe(Minecraft mc, AbstractContainerMenu menu) {
        if (mc.level == null) {
            return Optional.empty();
        }
        if (menu.slots.size() <= 1 || !(menu.getSlot(1).container instanceof CraftingContainer craftSlots)) {
            return Optional.empty();
        }
        CraftingInput input = craftSlots.asCraftInput();
        return mc.level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, mc.level);
    }

    private static boolean hasCraftableOutput(AbstractContainerMenu menu) {
        if (menu.slots.isEmpty()) {
            return false;
        }
        ItemStack result = menu.getSlot(0).getItem();
        return !result.isEmpty();
    }

    private static int[] getButtonPosition(AbstractContainerScreen<?> screen) {
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        if (screen instanceof InventoryScreen) {
            // Directly below the 2x2 crafting output slot
            return new int[]{left + 152, top + 54};
        }
        // Directly below the crafting arrow on the 3x3 Crafting Table
        return new int[]{left + 90, top + 54};
    }

    private static class PendingCraftTask {
        final int containerId;
        final RecipeHolder<CraftingRecipe> recipe;
        int batchesRemaining;
        int waitTicks = 1;
        boolean waitingForCraftResult = false;

        PendingCraftTask(int containerId, RecipeHolder<CraftingRecipe> recipe, int batchesRemaining) {
            this.containerId = containerId;
            this.recipe = recipe;
            this.batchesRemaining = batchesRemaining;
        }
    }
}
