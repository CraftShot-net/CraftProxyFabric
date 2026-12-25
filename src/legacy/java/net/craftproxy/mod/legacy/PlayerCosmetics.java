package net.craftproxy.mod.legacy;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.managers.CapeManager;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.Team;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;

/** Capes, name badges and the own name tag: what mixins do on newer versions. */
public final class PlayerCosmetics {
    private static final String[] CAPE_FIELD = {"locationCape", "field_178862_f"};
    /** A logo is as high as a letter; one pixel stays free behind it. */
    private static final int LOGO = 7;
    private static final int LOGO_STEP = LOGO + 1;

    // --- Capes ---

    /** Player whose cape is replaced while they are drawn, and the cape Minecraft knows for them. */
    private NetworkPlayerInfo dressed;
    private ResourceLocation ownCape;

    /** Hands our texture to Minecraft's cape layer, only while this player is drawn. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void beforePlayer(RenderPlayerEvent.Pre event) {
        undress();
        ResourceLocation cape = CapeManager.getCapeForUUID(event.entityPlayer.getUniqueID());
        if (cape == null || !(event.entityPlayer instanceof AbstractClientPlayer player) || !player.hasPlayerInfo()) return;
        // The entry the player keeps: the tab list can hold a newer one that is not used for drawing
        NetworkPlayerInfo info = ReflectionHelper.getPrivateValue(AbstractClientPlayer.class, player, "playerInfo", "field_175157_a");
        ownCape = info.getLocationCape();
        dressed = info;
        ReflectionHelper.setPrivateValue(NetworkPlayerInfo.class, info, cape, CAPE_FIELD);
    }

    @SubscribeEvent
    public void afterPlayer(RenderPlayerEvent.Post event) {
        undress();
    }

    private void undress() {
        if (dressed == null) return;
        ReflectionHelper.setPrivateValue(NetworkPlayerInfo.class, dressed, ownCape, CAPE_FIELD);
        dressed = null;
        ownCape = null;
    }

    // --- Name tags ---

    private static final Method CAN_RENDER_NAME = ReflectionHelper.findMethod(RendererLivingEntity.class, null,
            new String[]{"canRenderName", "func_177070_b"}, EntityLivingBase.class);

    /** Player whose name tag has room for the logos while it is drawn, and that room. */
    private EntityPlayer tagged;
    private IChatComponent tagRoom;

    /** Puts spaces in front of the name, so Minecraft centers logos and name together on one background. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void beforeName(RenderLivingEvent.Specials.Pre<?> event) {
        removeRoom();
        if (!(event.entity instanceof EntityPlayer player)) return;
        String logos = ModBadgeManager.glyphs(player.getUniqueID());
        if (logos == null) return;
        tagged = player;
        tagRoom = new ChatComponentText(room(logos));
        player.addPrefix(tagRoom);
    }

    private void removeRoom() {
        if (tagged == null) return;
        tagged.getPrefixes().remove(tagRoom);
        tagged = null;
        tagRoom = null;
    }

    /** A space is 4 wide, half a logo. */
    private static String room(String logos) {
        StringBuilder room = new StringBuilder();
        for (int i = 0; i < logos.length(); i++) room.append("  ");
        return room.toString();
    }

    @SubscribeEvent
    public void afterName(RenderLivingEvent.Specials.Post<?> event) {
        if (!(event.entity instanceof EntityPlayer player)) return;
        String name = player.getDisplayName().getFormattedText();
        String logos = player == tagged ? ModBadgeManager.glyphs(player.getUniqueID()) : null;
        removeRoom();
        RenderManager manager = event.renderer.getRenderManager();
        if (manager.livingPlayer == null) return;
        double y = event.y;
        if (showsOwnName(player, manager)) {
            new NameTag(manager).draw(player, name, event.x, y, event.z);
        } else {
            double distance = player.getDistanceSqToEntity(manager.livingPlayer);
            double range = player.isSneaking() ? RendererLivingEntity.NAME_TAG_RANGE_SNEAK : RendererLivingEntity.NAME_TAG_RANGE;
            if (distance >= range * range || !vanillaShowsName(event.renderer, player)) return;
            // Minecraft moves the name up for the score line below it
            if (!player.isSneaking() && distance < 100 && player.getWorldScoreboard().getObjectiveInDisplaySlot(2) != null) {
                y += manager.getFontRenderer().FONT_HEIGHT * 1.15F * NAME_SCALE;
            }
        }
        if (logos != null) drawBadge(manager, player, name, logos, event.x, y, event.z);
    }

    private static boolean vanillaShowsName(RendererLivingEntity<?> renderer, EntityPlayer player) {
        try {
            return (boolean) CAN_RENDER_NAME.invoke(renderer, player);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** "Show your name tag": in third person, with the rules other players' tags follow. */
    private static boolean showsOwnName(EntityPlayer player, RenderManager manager) {
        Minecraft mc = Minecraft.getMinecraft();
        if (player != mc.thePlayer || player != mc.getRenderViewEntity() || !ClientSettings.get(Toggle.SHOW_OWN_NAMETAG)) return false;
        if (mc.gameSettings.thirdPersonView == 0 || !Minecraft.isGuiEnabled()) return false;
        // Off only while the player model in the inventory is drawn
        if (!manager.isRenderShadow()) return false;
        if (player.isInvisible() || player.riddenByEntity != null) return false;
        Team team = player.getTeam();
        return team == null || team.getNameTagVisibility() != Team.EnumVisible.NEVER
                && team.getNameTagVisibility() != Team.EnumVisible.HIDE_FOR_OWN_TEAM;
    }

    /** Only to reach Minecraft's name tag drawing, which is meant for renderers. */
    private static final class NameTag extends Render<Entity> {
        NameTag(RenderManager manager) {
            super(manager);
        }

        void draw(Entity entity, String name, double x, double y, double z) {
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            renderLivingLabel(entity, name, x, y, z, 64);
        }

        @Override
        protected ResourceLocation getEntityTexture(Entity entity) {
            return null;
        }
    }

    private static final float NAME_SCALE = 0.02666667F;

    /** Draws the logos into the room in front of the name, faint through walls like the name. */
    private static void drawBadge(RenderManager manager, EntityPlayer player, String name, String logos, double x, double y, double z) {
        FontRenderer font = manager.getFontRenderer();
        int left = -font.getStringWidth(name) / 2;
        boolean sneaking = player.isSneaking() && player != Minecraft.getMinecraft().thePlayer;
        GlStateManager.pushMatrix();
        GlStateManager.translate((float) x, (float) y + player.height + 0.5F, (float) z);
        GL11.glNormal3f(0, 1, 0);
        GlStateManager.rotate(-manager.playerViewY, 0, 1, 0);
        GlStateManager.rotate(manager.playerViewX, 1, 0, 0);
        GlStateManager.scale(-NAME_SCALE, -NAME_SCALE, NAME_SCALE);
        if (sneaking) GlStateManager.translate(0, 9.374999F, 0);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
        if (!sneaking) GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.enableTexture2D();
        GlStateManager.color(1, 1, 1, 0.125F);
        drawLogos(logos, left, 0);
        if (!sneaking) {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.color(1, 1, 1, 1);
            drawLogos(logos, left, 0);
        }
        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.popMatrix();
    }

    private static void drawLogos(String logos, int x, int y) {
        for (int i = 0; i < logos.length(); i++) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(CraftProxy.id(ModBadgeManager.texture(logos.charAt(i))));
            Gui.drawModalRectWithCustomSizedTexture(x + i * LOGO_STEP, y, 0, 0, LOGO, LOGO, LOGO, LOGO);
        }
    }

    // --- Tab list ---

    /** Puts our tab list in, unless another mod already brought its own. */
    static void installTabList() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.ingameGUI == null || mc.ingameGUI.getTabList().getClass() != GuiPlayerTabOverlay.class) return;
        ReflectionHelper.setPrivateValue(GuiIngame.class, mc.ingameGUI, new TabList(mc, mc.ingameGUI), "overlayPlayerList", "field_175196_v");
    }

    /** Makes room in front of the name with spaces, so the columns get the right width, and draws the logos there. */
    private static final class TabList extends GuiPlayerTabOverlay {
        private final Minecraft mc;

        TabList(Minecraft mc, GuiIngame gui) {
            super(mc, gui);
            this.mc = mc;
        }

        @Override
        public String getPlayerName(NetworkPlayerInfo info) {
            String name = super.getPlayerName(info);
            String logos = ModBadgeManager.glyphs(info.getGameProfile().getId());
            if (logos == null) return name;
            return room(logos) + name;
        }

        /** Called for every line, with the place of its name. */
        @Override
        protected void drawPing(int width, int x, int y, NetworkPlayerInfo info) {
            super.drawPing(width, x, y, info);
            String logos = ModBadgeManager.glyphs(info.getGameProfile().getId());
            if (logos == null) return;
            boolean heads = mc.isIntegratedServerRunning() || mc.getNetHandler().getNetworkManager().getIsencrypted();
            GlStateManager.enableBlend();
            GlStateManager.color(1, 1, 1, 1);
            drawLogos(logos, x + (heads ? 9 : 0), y);
        }
    }
}
