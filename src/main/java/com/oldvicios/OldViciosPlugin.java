package com.oldvicios;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.oldvicios.loot.KillCountService;
import com.oldvicios.loot.RaidParty;
import com.oldvicios.party.PartyApi;
import com.oldvicios.party.PartyContext;
import com.oldvicios.party.PartyFinderPanel;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.concurrent.ScheduledExecutorService;
import javax.imageio.ImageIO;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.MenuAction;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.WorldType;
import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.clan.ClanTitle;
import net.runelite.api.events.ClanChannelChanged;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.Notifier;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.game.ChatIconManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.OverlayMenuClicked;
import net.runelite.client.events.NpcLootReceived;
import net.runelite.client.events.PlayerLootReceived;
import net.runelite.client.events.ServerNpcLoot;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.hiscore.HiscoreClient;
import net.runelite.client.hiscore.HiscoreEndpoint;
import net.runelite.client.hiscore.HiscoreResult;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayMenuEntry;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;
import net.runelite.client.util.Text;
import net.runelite.http.api.loottracker.LootRecordType;

@Slf4j
@PluginDescriptor(
	name = "OldVicios",
	description = "Plugin oficial do clã OldVicios",
	tags = {"clan", "oldvicios", "discord", "drops", "pets", "pk"}
)
public class OldViciosPlugin extends Plugin
{
	// Mundos que não contam para o clã (contas temporárias / sem progresso real)
	private static final Set<WorldType> IGNORED_WORLDS = EnumSet.of(
		WorldType.SEASONAL,
		WorldType.DEADMAN,
		WorldType.TOURNAMENT_WORLD,
		WorldType.BETA_WORLD,
		WorldType.NOSAVE_MODE,
		WorldType.FRESH_START_WORLD,
		WorldType.LAST_MAN_STANDING,
		WorldType.PVP_ARENA
	);

	private static final String PET_FOLLOWING = "You have a funny feeling like you're being followed.";
	private static final String PET_BACKPACK = "You feel something weird sneaking into your backpack.";

	/** Baú onde se abrem as loot keys de PK; o RuneLite registra o loot com este nome. */
	static final String LOOT_CHEST = "Loot Chest";
	private static final Set<Integer> LOOT_KEYS = Set.of(
		ItemID.WILDY_LOOT_KEY0, ItemID.WILDY_LOOT_KEY1, ItemID.WILDY_LOOT_KEY2, ItemID.WILDY_LOOT_KEY3, ItemID.WILDY_LOOT_KEY4);
	/**
	 * O PK na morte espera estes ticks: se uma loot key entrou no inventário perto da kill, o loot sai quando
	 * a key for aberta no Loot Chest. Sem loot key (opção desligada no jogo), sai na morte, como antes.
	 */
	private static final int PK_LOOT_KEY_WAIT_TICKS = 2;

	private static final long DEFAULT_MIN_LOOT_VALUE = 3_000_000L;
	private static final String CLAN_NAME = "oldvicios";
	private static final long UPDATES_POLL_SECONDS = 45;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private OldViciosConfig config;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ItemManager itemManager;

	@Inject
	private DrawManager drawManager;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private OldViciosApi api;

	@Inject
	private Notifier notifier;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ChatIconManager chatIconManager;

	@Inject
	private SpriteManager spriteManager;

	@Inject
	private HiscoreClient hiscoreClient;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private Gson gson;

	@Inject
	private EventBus eventBus;

	@Inject
	private ConfigManager configManager;

	@Inject
	private KillCountService killCountService;

	private OldViciosPanel panel;
	private NavigationButton navButton;
	private ScheduledFuture<?> updatesPoll;
	// Última notificação já vista (null = ainda não sabemos; a 1ª consulta só pega o cursor)
	private volatile Integer updatesCursor;
	// contentVersion do último /updates: as abas só recarregam quando ele muda
	private volatile String contentVersion;
	// Imagens dos cards: baixadas uma vez por sessão
	private final Map<String, BufferedImage> imageCache = new ConcurrentHashMap<>();

	private boolean authPending;
	// Nick conectado; o cabeçalho mostra "[cargo no CC] nick" assim que o clã carregar
	private volatile String connectedName;
	private boolean headerPending;
	// Conectado ao backend E (se o clã do jogo já carregou) no clã OldVicios. Sem isso, nada do clã aparece.
	private volatile boolean connected;
	// Lido também pelo OkHttp (aba Grupos)
	private volatile String accountId;
	private volatile long minLootValue = DEFAULT_MIN_LOOT_VALUE;

	/** PKs na morte esperando para ver se veio loot key (client thread). */
	private final List<PendingPk> pendingPks = new ArrayList<>();
	/** Loot keys no inventário (-1 = ainda não lido) e o tick em que a última entrou. */
	private int lootKeysInInventory = -1;
	private int lastLootKeyTick = Integer.MIN_VALUE;

	private static final class PendingPk
	{
		final String victim;
		final Collection<ItemStack> items;
		final int tick;

		PendingPk(String victim, Collection<ItemStack> items, int tick)
		{
			this.victim = victim;
			this.items = items;
			this.tick = tick;
		}
	}

	@Override
	protected void startUp()
	{
		PartyApi partyApi = new PartyApi(okHttpClient, gson, OldViciosApi.BASE_URL, OldViciosApi.VERSION, () -> accountId);
		PartyFinderPanel partyFinder = new PartyFinderPanel(spriteManager, partyApi, partyContext());
		panel = new OldViciosPanel(this::loadImage, this::openConfig, partyFinder, pollListener());
		addNavigationButton();
		updatesPoll = executor.scheduleWithFixedDelay(this::pollUpdates, 0, UPDATES_POLL_SECONDS, TimeUnit.SECONDS);

		if (client.getGameState() == GameState.LOGGED_IN)
		{
			authPending = true;
		}
		else
		{
			showWelcome(loggedOutMessage());
		}
	}

	@Override
	protected void shutDown()
	{
		if (updatesPoll != null)
		{
			updatesPoll.cancel(false);
			updatesPoll = null;
		}
		updatesCursor = null;
		contentVersion = null;
		clientToolbar.removeNavigation(navButton);
		navButton = null;
		if (panel != null)
		{
			panel.shutdown();
		}
		panel = null;
		imageCache.clear();
		authPending = false;
		accountId = null;
	}

	/**
	 * Abre a tela de configuração do plugin. Usa o mesmo evento do "Configure" dos overlays,
	 * que o ConfigPlugin do RuneLite trata abrindo o painel de config do plugin dono.
	 */
	private void openConfig()
	{
		Overlay owner = new Overlay(this)
		{
			@Override
			public java.awt.Dimension render(java.awt.Graphics2D graphics)
			{
				return null;
			}
		};
		eventBus.post(new OverlayMenuClicked(new OverlayMenuEntry(MenuAction.RUNELITE_OVERLAY_CONFIG, "", ""), owner));
	}

	private void addNavigationButton()
	{
		navButton = NavigationButton.builder()
			.tooltip("OldVicios")
			.icon(icon())
			.priority(config.sidebarPriority())
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		// Move o ícone na barra lateral na hora, sem reiniciar o plugin
		if (OldViciosConfig.GROUP.equals(event.getGroup()) && "sidebarPriority".equals(event.getKey()) && navButton != null)
		{
			clientToolbar.removeNavigation(navButton);
			addNavigationButton();
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		// LOGGED_IN chega de novo depois de toda tela de "Loading" (teleporte, troca de mundo,
		// instância). Reconectar aí limpava o painel a cada loading. Trocar de conta passa pela
		// LOGIN_SCREEN, que desconecta, então basta autenticar quando ainda não está conectado.
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			if (!connected)
			{
				authPending = true;
			}
		}
		else if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			connectedName = null;
			headerPending = false;
			authPending = false;
			accountId = null;
			updatesCursor = null;
			contentVersion = null;
			// Pode entrar outra conta: KC, PK pendente e loot keys eram desta
			killCountService.reset();
			pendingPks.clear();
			lootKeysInInventory = -1;
			lastLootKeyTick = Integer.MIN_VALUE;
			disconnect(loggedOutMessage());
		}
	}

	@Subscribe
	public void onClanChannelChanged(ClanChannelChanged event)
	{
		if (connectedName != null)
		{
			updateHeader();
		}
	}

	/** Cabeçalho "[ícone do cargo no CC] nick". Roda na client thread; tenta de novo se o clã não carregou. */
	private void updateHeader()
	{
		String name = connectedName;
		if (name == null)
		{
			return;
		}
		ClanSettings settings = client.getClanSettings();
		// Checagem extra do lado do jogo (a de verdade é no servidor, pelo WOM)
		if (settings != null && settings.getName() != null
			&& !CLAN_NAME.equals(settings.getName().replaceAll("[^A-Za-z0-9]", "").toLowerCase()))
		{
			disconnect("Você não está no clã OldVicios");
			return;
		}
		ClanMember member = settings != null ? settings.findMember(name) : null;
		ClanTitle title = member != null ? settings.titleForRank(member.getRank()) : null;
		if (title == null)
		{
			headerPending = true;
			onPanel(p -> p.setPlayer(null, null, name));
			return;
		}
		BufferedImage icon = chatIconManager.getRankImage(title);
		headerPending = icon == null;
		onPanel(p -> p.setPlayer(icon, title.getName(), name));
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		processPendingPks();

		if (headerPending && client.getTickCount() % 5 == 0)
		{
			updateHeader();
		}

		// O accountHash e o nome só ficam disponíveis alguns ticks depois do login
		if (!authPending || client.getAccountHash() == -1 || client.getLocalPlayer() == null
			|| client.getLocalPlayer().getName() == null)
		{
			return;
		}
		authPending = false;
		accountId = OldViciosApi.accountId(client.getAccountHash());
		authenticate(client.getLocalPlayer().getName());
	}

	private void authenticate(String playerName)
	{
		showWelcome("Conectando...");
		api.authenticate(accountId, playerName, result ->
		{
			if (result.ok())
			{
				if (result.data.has("minLootValue"))
				{
					minLootValue = result.data.get("minLootValue").getAsLong();
				}
				connectedName = result.data.get("playerName").getAsString();
				connected = true;
				configManager.setConfiguration(OldViciosConfig.GROUP, "hasConnected", true);
				clientThread.invokeLater(this::updateHeader);
				refreshContent();
				return;
			}
			disconnect(authErrorMessage(result));
		});
	}

	private static String authErrorMessage(OldViciosApi.Result result)
	{
		if (result.status == 403 && "beta_only".equals(result.error))
		{
			return "O plugin está em fase de testes com a staff. Em breve para todo o clã!";
		}
		if (result.status == 403 && "blocked".equals(result.error))
		{
			return "Acesso bloqueado pela staff";
		}
		if (result.status == 403)
		{
			return "Esta conta não está associada ao clã OldVicios";
		}
		if (result.status == 409)
		{
			return "Conta em revisão pela staff";
		}
		return "Servidor indisponível, tente relogar mais tarde";
	}

	// Eventos de loot: a KC é atualizada antes de enviar, como no Dink.

	@Subscribe
	public void onNpcLootReceived(NpcLootReceived event)
	{
		NPC npc = event.getNpc();
		if (KillCountService.isServerLootNpc(npc.getId()))
		{
			// Esses chegam pelo ServerNpcLoot
			return;
		}
		killCountService.onNpcKill(npc.getName(), npc.getId());
		if (config.sendDrops() && !KillCountService.SPECIAL_LOOT_NPC_IDS.contains(npc.getId()))
		{
			handleLoot(npc.getName(), event.getItems(), LootRecordType.NPC, false);
		}
	}

	/** Loot que o próprio servidor informa (NPCs mais novos, Yama, Sailing, Hallowed Sepulchre...). */
	@Subscribe
	public void onServerNpcLoot(ServerNpcLoot event)
	{
		NPCComposition npc = event.getComposition();
		String name = npc.getName();
		if (!KillCountService.isServerLootNpc(npc.getId()) && (name == null || !name.startsWith("Hallowed Sepulchre")))
		{
			// Esses chegam pelo NpcLootReceived
			return;
		}
		killCountService.onServerNpcLoot(name);
		if (config.sendDrops())
		{
			handleLoot(name, event.getItems(), LootRecordType.NPC, false);
		}
	}

	/** PK na morte: espera alguns ticks para ver se veio loot key (aí o loot sai no Loot Chest). */
	@Subscribe
	public void onPlayerLootReceived(PlayerLootReceived event)
	{
		if (config.sendPkDrops())
		{
			pendingPks.add(new PendingPk(event.getPlayer().getName(), event.getItems(), client.getTickCount()));
		}
	}

	@Subscribe
	public void onLootReceived(LootReceived event)
	{
		killCountService.onLoot(event);

		// Loot key aberta no Loot Chest: é o loot PK
		if (event.getType() == LootRecordType.EVENT && LOOT_CHEST.equals(event.getName()))
		{
			if (config.sendPkDrops())
			{
				handleLoot(LOOT_CHEST, event.getItems(), LootRecordType.EVENT, true);
			}
			return;
		}
		if (!config.sendDrops())
		{
			return;
		}
		if (event.getType() == LootRecordType.EVENT)
		{
			// Baús e raids (CoX, ToB, ToA, Barrows...), com o modo da raid no nome
			handleLoot(killCountService.getStandardizedSource(event), event.getItems(), LootRecordType.EVENT, false);
		}
		else if (event.getType() == LootRecordType.NPC && KillCountService.SPECIAL_LOOT_NPC_NAMES.contains(event.getName()))
		{
			// Araxxor, Whisperer, Royal Titans e Gauntlet: o RuneLite manda este evento em vez do NpcLootReceived
			String source = killCountService.getStandardizedSource(event);
			LootRecordType type = KillCountService.THE_GAUNTLET.equals(source) || KillCountService.CG_NAME.equals(source)
				? LootRecordType.EVENT : LootRecordType.NPC;
			handleLoot(source, event.getItems(), type, false);
		}
	}

	/** Conta as loot keys do inventário para saber quando entrou uma nova (kill com loot key). */
	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		if (event.getContainerId() != InventoryID.INV)
		{
			return;
		}
		int keys = 0;
		for (Item item : event.getItemContainer().getItems())
		{
			if (LOOT_KEYS.contains(item.getId()))
			{
				keys += item.getQuantity();
			}
		}
		if (lootKeysInInventory >= 0 && keys > lootKeysInInventory)
		{
			lastLootKeyTick = client.getTickCount();
		}
		lootKeysInInventory = keys;
	}

	private void processPendingPks()
	{
		if (pendingPks.isEmpty())
		{
			return;
		}
		int now = client.getTickCount();
		for (Iterator<PendingPk> it = pendingPks.iterator(); it.hasNext(); )
		{
			PendingPk pk = it.next();
			if (now - pk.tick < PK_LOOT_KEY_WAIT_TICKS)
			{
				continue;
			}
			it.remove();
			boolean keyOnGround = pk.items.stream().anyMatch(i -> LOOT_KEYS.contains(i.getId()));
			boolean keyInInventory = lastLootKeyTick >= pk.tick - PK_LOOT_KEY_WAIT_TICKS;
			if (keyOnGround || keyInInventory)
			{
				// Com loot key, o loot é enviado quando a key for aberta no Loot Chest
				continue;
			}
			handleLoot(pk.victim, pk.items, LootRecordType.PLAYER, true);
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() != ChatMessageType.GAMEMESSAGE)
		{
			return;
		}
		String message = Text.removeTags(event.getMessage());
		killCountService.onGameMessage(message);

		if (!config.sendDrops() || !canSubmit())
		{
			return;
		}
		if (PET_FOLLOWING.equals(message) || PET_BACKPACK.equals(message))
		{
			JsonObject payload = new JsonObject();
			payload.addProperty("type", "PET");
			payload.addProperty("playerName", client.getLocalPlayer().getName());
			submitWithScreenshot(payload, "Pet enviado ao Discord do OldVicios!");
		}
	}

	private boolean canSubmit()
	{
		if (accountId == null || client.getLocalPlayer() == null)
		{
			return false;
		}
		for (WorldType type : client.getWorldType())
		{
			if (IGNORED_WORLDS.contains(type))
			{
				return false;
			}
		}
		return true;
	}

	/**
	 * @param type NPC (kill), EVENT (raid, baú, Loot Chest) ou PLAYER (PK na morte)
	 * @param pk   vai para o canal de PK, sem valor mínimo
	 */
	private void handleLoot(String source, Collection<ItemStack> stacks, LootRecordType type, boolean pk)
	{
		if (!canSubmit())
		{
			return;
		}

		// Agrupa itens repetidos e soma o valor (GE)
		Map<Integer, int[]> quantities = new LinkedHashMap<>();
		for (ItemStack stack : stacks)
		{
			int id = itemManager.canonicalize(stack.getId());
			quantities.computeIfAbsent(id, k -> new int[1])[0] += stack.getQuantity();
		}

		// Igual ao Dink (e ao backend): só vale se algum item, sozinho, atingir o mínimo
		long highestStack = 0;
		JsonArray items = new JsonArray();
		for (Map.Entry<Integer, int[]> entry : quantities.entrySet())
		{
			int id = entry.getKey();
			int quantity = entry.getValue()[0];
			long price = itemManager.getItemPrice(id);
			highestStack = Math.max(highestStack, price * quantity);

			JsonObject item = new JsonObject();
			item.addProperty("id", id);
			item.addProperty("name", itemManager.getItemComposition(id).getName());
			item.addProperty("quantity", quantity);
			item.addProperty("priceEach", price);
			items.add(item);
		}

		// Loot PK não tem mínimo
		if (!pk && highestStack < minLootValue)
		{
			return;
		}

		JsonObject payload = new JsonObject();
		payload.addProperty("type", "LOOT");
		payload.addProperty("playerName", client.getLocalPlayer().getName());
		payload.addProperty("pk", pk);
		payload.addProperty("category", type.name());
		if (source != null)
		{
			payload.addProperty("source", source);
		}
		payload.add("items", items);
		payload.addProperty("world", client.getWorld());
		payload.addProperty("template", config.lootMessage());
		if (!pk && source != null)
		{
			Integer killCount = killCountService.getKillCount(type, source);
			if (killCount != null && killCount > 0)
			{
				payload.addProperty("killCount", killCount);
			}
			// Party só em raid, e só o número (nunca os nomes)
			Integer partySize = type == LootRecordType.EVENT ? RaidParty.size(client, source) : null;
			if (partySize != null)
			{
				payload.addProperty("partySize", partySize);
			}
		}
		submitWithScreenshot(payload, pk ? "Loot PK enviado ao Discord do OldVicios!" : "Drop enviado ao Discord do OldVicios!");
	}

	private void submitWithScreenshot(JsonObject payload, String successMessage)
	{
		String id = accountId;
		drawManager.requestNextFrameListener(image ->
			executor.execute(() ->
			{
				byte[] png = toPng(ImageUtil.bufferedImageFromImage(image));
				api.submitLoot(id, payload, png, result ->
				{
					if (result.ok() && result.data.has("sent") && result.data.get("sent").getAsBoolean())
					{
						clientThread.invokeLater(() ->
							client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", successMessage, null));
					}
					else if (!result.ok())
					{
						log.debug("OldVicios loot submit failed: status={} error={}", result.status, result.error);
					}
				});
			}));
	}

	private static byte[] toPng(BufferedImage image)
	{
		try (ByteArrayOutputStream out = new ByteArrayOutputStream())
		{
			ImageIO.write(image, "png", out);
			return out.toByteArray();
		}
		catch (IOException e)
		{
			log.debug("OldVicios screenshot encode failed", e);
			return null;
		}
	}

	/** Tira o acesso ao conteúdo do clã e mostra o motivo no cabeçalho. */
	private void disconnect(String reason)
	{
		connected = false;
		connectedName = null;
		headerPending = false;
		showWelcome(reason);
	}

	private void refreshContent()
	{
		String id = accountId;
		if (!connected || id == null)
		{
			return;
		}
		Runnable denied = () -> disconnect("Seu acesso ao conteúdo do clã foi removido");
		api.fetchCards("notices", id, cards -> onPanel(p -> p.setNotices(cards)), denied);
		api.fetchCards("events", id, cards -> onPanel(p -> p.setEvents(cards)), denied);
		refreshPoll();
	}

	/** Votação do topo da aba Eventos. */
	private void refreshPoll()
	{
		String id = accountId;
		if (!connected || id == null)
		{
			return;
		}
		api.fetchPoll(id, snapshot -> onPanel(p -> p.setPoll(snapshot)),
			() -> disconnect("Seu acesso ao conteúdo do clã foi removido"));
	}

	private PollPanel.Listener pollListener()
	{
		return new PollPanel.Listener()
		{
			@Override
			public void vote(int pollId, int option)
			{
				String id = accountId;
				if (!connected || id == null)
				{
					onPanel(p -> p.pollVoteFailed("Conecte-se ao clã para votar"));
					return;
				}
				api.vote(id, pollId, option, snapshot -> onPanel(p -> p.setPoll(snapshot)), error ->
				{
					boolean gone = "poll_closed".equals(error) || "not_found".equals(error);
					onPanel(p -> p.pollVoteFailed(gone ? "A votação já encerrou" : "Não foi possível votar. Tente de novo."));
					if (gone)
					{
						refreshPoll();
					}
				});
			}

			@Override
			public void refresh()
			{
				refreshPoll();
			}
		};
	}

	private void pollUpdates()
	{
		String id = accountId;
		if (!connected || id == null)
		{
			return;
		}
		Integer since = updatesCursor;
		api.fetchUpdates(id, since, result ->
		{
			if (result.status == 401 || result.status == 403)
			{
				disconnect("Seu acesso ao conteúdo do clã foi removido");
				return;
			}
			if (!result.ok())
			{
				return;
			}
			updatesCursor = result.data.get("cursor").getAsInt();

			// Edição e remoção não geram notificação: o contentVersion avisa que as abas mudaram
			String version = result.data.has("contentVersion") && !result.data.get("contentVersion").isJsonNull()
				? result.data.get("contentVersion").getAsString() : null;
			String previous = contentVersion;
			contentVersion = version;
			boolean refresh = version != null && previous != null && !version.equals(previous);

			JsonArray messages = since != null && result.data.has("messages") ? result.data.getAsJsonArray("messages") : new JsonArray();
			for (JsonElement element : messages)
			{
				JsonObject message = element.getAsJsonObject();
				String kind = message.get("kind").getAsString();
				String title = message.get("title").getAsString();
				String text = message.has("text") && !message.get("text").isJsonNull() ? message.get("text").getAsString() : null;
				notify(title, text);
				refresh |= "EVENT".equals(kind) || "NOTICE".equals(kind) || "POLL".equals(kind);
			}
			if (refresh)
			{
				refreshContent();
			}
		});
	}

	private void notify(String title, String text)
	{
		String line = text != null ? title + " - " + text : title;
		clientThread.invokeLater(() ->
		{
			if (config.chatNotifications() && client.getGameState() == GameState.LOGGED_IN)
			{
				chatMessageManager.queue(QueuedMessage.builder()
					.type(ChatMessageType.CONSOLE)
					.runeLiteFormattedMessage(new ChatMessageBuilder()
						.append(ChatColorType.HIGHLIGHT)
						.append("[OldVicios] ")
						.append(ChatColorType.NORMAL)
						.append(line)
						.build())
					.build());
			}
			notifier.notify(config.notification(), "OldVicios: " + line);
		});
	}

	/** O que a aba Grupos lê do jogo: dados do jogador (client thread), hiscore (KC) e avisos no chat. */
	private PartyContext partyContext()
	{
		return new PartyContext()
		{
			@Override
			public void localPlayer(Consumer<PartyContext.LocalPlayer> callback)
			{
				clientThread.invokeLater(() ->
				{
					Player player = client.getLocalPlayer();
					PartyContext.LocalPlayer info = client.getGameState() == GameState.LOGGED_IN && player != null
						? new PartyContext.LocalPlayer(player.getCombatLevel(), client.getAccountType(), client.getWorld())
						: null;
					SwingUtilities.invokeLater(() -> callback.accept(info));
				});
			}

			@Override
			public void hiscores(String playerName, Consumer<HiscoreResult> callback)
			{
				hiscoreClient.lookupAsync(playerName, HiscoreEndpoint.NORMAL).whenComplete((result, error) ->
				{
					if (error != null)
					{
						log.debug("OldVicios hiscore lookup failed for {}", playerName, error);
					}
					SwingUtilities.invokeLater(() -> callback.accept(error == null ? result : null));
				});
			}

			@Override
			public void notify(String message)
			{
				OldViciosPlugin.this.notify(message, null);
			}
		};
	}

	/** Entrega a imagem do card na EDT, do cache ou baixando. */
	private void loadImage(CardPanel.Kind kind, ContentCard card, Consumer<BufferedImage> callback)
	{
		String tab = kind == CardPanel.Kind.EVENT ? "events" : "notices";
		// imageVersion na chave: se a staff trocar a imagem, baixa de novo
		String key = tab + "/" + card.id + "/" + card.imageVersion;
		BufferedImage cached = imageCache.get(key);
		if (cached != null)
		{
			callback.accept(cached);
			return;
		}
		String id = accountId;
		if (id == null)
		{
			return;
		}
		api.fetchImage(tab, card.id, id, image ->
		{
			if (image != null)
			{
				imageCache.put(key, image);
				SwingUtilities.invokeLater(() -> callback.accept(image));
			}
		});
	}

	private void onPanel(Consumer<OldViciosPanel> action)
	{
		OldViciosPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(() -> action.accept(p));
		}
	}

	private String loggedOutMessage()
	{
		return config.hasConnected()
			? "Faça login no RuneScape para acessar o conteúdo do clã."
			: "Entre no jogo com a sua conta associada ao clã para conectar.";
	}

	private void showWelcome(String text)
	{
		OldViciosPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(() -> p.showWelcome(text));
		}
	}

	private static BufferedImage icon()
	{
		return ImageUtil.loadImageResource(OldViciosPlugin.class, "OV_LOGO_NAVBAR.png");
	}

	@Provides
	OldViciosConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(OldViciosConfig.class);
	}
}
