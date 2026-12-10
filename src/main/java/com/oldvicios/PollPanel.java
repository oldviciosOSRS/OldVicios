package com.oldvicios;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Votação fixada no topo da aba Eventos. Começa minimizada; um clique no cartão abre ou fecha, e só o
 * clique numa opção conta como voto. Borda amarela enquanto está aberta, cinza depois de encerrada.
 * Antes de votar as opções são botões; depois viram barras com a porcentagem, e clicar em outra troca o voto.
 * Todos os métodos rodam na Swing EDT.
 */
class PollPanel extends JPanel
{
	/** Ações que dependem do servidor; o plugin responde chamando setPoll ou voteFailed. */
	interface Listener
	{
		void vote(int pollId, int option);

		/** Busca a votação de novo (ao abrir o cartão, para mostrar o resultado atualizado, e quando o prazo acaba). */
		void refresh();
	}

	// O "Encerra em" muda de minuto em minuto no máximo
	private static final int TICK_MS = 30_000;
	// Largura do texto antes do cartão ser exibido (depois acompanha a largura real)
	private static final int DEFAULT_TEXT_WIDTH = 180;
	private static final int PERCENT_WIDTH = 36;
	// Espaço padrão entre as partes do cartão; só o "+ Ver resultado" / "- Ver menos" tem um pouco mais
	private static final int GAP = 5;
	private static final int TOGGLE_GAP = 9;
	private static final Color GREEN = ColorScheme.PROGRESS_COMPLETE_COLOR;
	private static final Color ERROR = ColorScheme.PROGRESS_ERROR_COLOR;
	private static final Color BAR = ColorScheme.BRAND_ORANGE;

	private final Listener listener;
	private final Timer tick;
	private Poll poll;
	private long clockOffsetMs;
	private boolean expanded;
	private boolean busy;
	private boolean expiryRefreshed;
	private String error;
	private JLabel summary;
	private int renderedWidth;

	PollPanel(Listener listener)
	{
		this.listener = listener;
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		setVisible(false);

		// mousePressed (e não mouseClicked): o clicked é descartado se o mouse mexer um pixel
		addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e) && poll != null)
				{
					setExpanded(!expanded);
				}
			}
		});
		// Quebra de linha acompanha a largura do painel
		addComponentListener(new ComponentAdapter()
		{
			@Override
			public void componentResized(ComponentEvent e)
			{
				if (getWidth() != renderedWidth)
				{
					render();
				}
			}
		});

		tick = new Timer(TICK_MS, e -> onTick());
	}

	/** Mostra a votação (null esconde o cartão). A mesma votação mantém aberto/fechado; uma nova começa minimizada. */
	void setPoll(Poll poll, long clockOffsetMs)
	{
		boolean samePoll = this.poll != null && poll != null && this.poll.id == poll.id;
		if (!samePoll)
		{
			expanded = false;
			expiryRefreshed = false;
		}
		this.poll = poll;
		this.clockOffsetMs = clockOffsetMs;
		busy = false;
		error = null;
		if (poll == null || poll.closed)
		{
			tick.stop();
		}
		else if (!tick.isRunning())
		{
			tick.start();
		}
		setVisible(poll != null);
		render();
	}

	void voteFailed(String message)
	{
		busy = false;
		error = message;
		render();
	}

	void shutdown()
	{
		tick.stop();
	}

	private void setExpanded(boolean expanded)
	{
		this.expanded = expanded;
		error = null;
		render();
		if (expanded)
		{
			listener.refresh();
		}
	}

	private void vote(int option)
	{
		if (busy || poll == null || poll.closed)
		{
			return;
		}
		busy = true;
		error = null;
		listener.vote(poll.id, option);
	}

	private void onTick()
	{
		if (poll == null || poll.closed)
		{
			tick.stop();
			return;
		}
		// Chegou a hora: o servidor encerra e devolve o resultado final
		if (remainingMs() <= 0 && !expiryRefreshed)
		{
			expiryRefreshed = true;
			listener.refresh();
		}
		if (summary != null)
		{
			summary.setText(summaryText());
		}
	}

	private long remainingMs()
	{
		try
		{
			return Instant.parse(poll.endsAt).toEpochMilli() - (System.currentTimeMillis() + clockOffsetMs);
		}
		catch (DateTimeParseException | NullPointerException e)
		{
			return 0;
		}
	}

	private List<String> optionTexts()
	{
		List<String> texts = new ArrayList<>();
		for (Poll.Option option : poll.options())
		{
			texts.add(option.text != null ? option.text : "");
		}
		return texts;
	}

	private String summaryText()
	{
		String votes = PollText.votesLabel(poll.totalVotes);
		if (poll.closed)
		{
			return votes;
		}
		long remaining = remainingMs();
		return votes + " · " + (remaining > 0 ? "Encerra em " + PollText.remaining(remaining) : "Encerrando...");
	}

	private void render()
	{
		removeAll();
		summary = null;
		if (poll == null)
		{
			revalidate();
			repaint();
			return;
		}
		boolean open = !poll.closed;
		setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createLineBorder(open ? OldViciosPanel.YELLOW : ColorScheme.MEDIUM_GRAY_COLOR),
			BorderFactory.createEmptyBorder(6, 6, 8, 6)));
		renderedWidth = getWidth();
		int width = textWidth();

		add(label(open ? "Poll OldVicios" : "Poll OldVicios · encerrada", FontManager.getRunescapeSmallFont(),
			open ? OldViciosPanel.YELLOW : ColorScheme.LIGHT_GRAY_COLOR));
		add(Box.createVerticalStrut(GAP));
		add(wrapped(poll.question, FontManager.getRunescapeBoldFont(), Color.WHITE, width));
		add(Box.createVerticalStrut(GAP));
		summary = label(summaryText(), FontManager.getRunescapeSmallFont(), ColorScheme.LIGHT_GRAY_COLOR);
		add(summary);

		if (expanded)
		{
			add(Box.createVerticalStrut(GAP));
			if (poll.showsResults())
			{
				addResults(width);
			}
			else
			{
				addButtons(width);
			}
		}
		else
		{
			addCollapsedLine(width);
		}

		if (error != null)
		{
			add(Box.createVerticalStrut(GAP));
			add(wrapped(error, FontManager.getRunescapeSmallFont(), ERROR, width));
		}

		// A fonte do RuneScape não tem setas (▾▴); + e - existem
		String toggle = expanded ? "- Ver menos" : poll.showsResults() ? "+ Ver resultado" : "+ Votar";
		add(Box.createVerticalStrut(TOGGLE_GAP));
		add(label(toggle, FontManager.getRunescapeSmallFont(), OldViciosPanel.YELLOW));
		revalidate();
		repaint();
	}

	/** Minimizado: o voto do jogador ou, encerrada, quem venceu. */
	private void addCollapsedLine(int width)
	{
		String line;
		Color color;
		if (poll.closed)
		{
			int[] votes = poll.votes();
			line = PollText.result(optionTexts(), votes);
			color = PollText.winners(votes).isEmpty() ? ColorScheme.LIGHT_GRAY_COLOR : OldViciosPanel.YELLOW;
		}
		else if (poll.myVote != null && poll.myVote >= 0 && poll.myVote < poll.options().size())
		{
			line = "Seu voto: " + optionTexts().get(poll.myVote);
			color = GREEN;
		}
		else
		{
			return;
		}
		add(Box.createVerticalStrut(GAP));
		add(wrapped(line, FontManager.getRunescapeSmallFont(), color, width));
	}

	/** Antes de votar: um botão por opção. */
	private void addButtons(int width)
	{
		List<String> texts = optionTexts();
		for (int i = 0; i < texts.size(); i++)
		{
			final int option = i;
			JPanel row = new JPanel(new BorderLayout());
			row.setBackground(ColorScheme.DARK_GRAY_COLOR);
			row.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
			row.add(wrapped(texts.get(i), FontManager.getRunescapeSmallFont(), Color.WHITE, width - 12), BorderLayout.CENTER);
			clickable(row, ColorScheme.DARK_GRAY_COLOR, () -> vote(option));
			if (i > 0)
			{
				add(Box.createVerticalStrut(GAP));
			}
			add(stretch(row));
		}
	}

	/** Depois de votar (ou encerrada): barras com a porcentagem. Aberta, clicar em outra opção troca o voto. */
	private void addResults(int width)
	{
		List<String> texts = optionTexts();
		int[] votes = poll.votes();
		int[] percent = PollText.percentages(votes);
		List<Integer> winners = poll.closed ? PollText.winners(votes) : new ArrayList<>();
		for (int i = 0; i < texts.size(); i++)
		{
			final int option = i;
			boolean mine = poll.myVote != null && poll.myVote == i;
			boolean winner = winners.contains(i);
			Color color = winner ? OldViciosPanel.YELLOW : mine ? GREEN : ColorScheme.LIGHT_GRAY_COLOR;

			JPanel top = new JPanel(new BorderLayout(4, 0));
			top.setOpaque(false);
			String name = texts.get(i) + (mine ? " (seu voto)" : "");
			top.add(wrapped(name, FontManager.getRunescapeSmallFont(), color, width - PERCENT_WIDTH), BorderLayout.CENTER);
			top.add(label(percent[i] + "%", FontManager.getRunescapeSmallFont(), color), BorderLayout.EAST);

			JPanel row = new JPanel();
			row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
			row.setBackground(getBackground());
			row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
			row.add(stretch(top));
			row.add(Box.createVerticalStrut(2));
			row.add(new Bar(percent[i] / 100f, winner ? OldViciosPanel.YELLOW : mine ? GREEN : BAR));
			if (!poll.closed && !mine)
			{
				clickable(row, getBackground(), () -> vote(option));
			}
			if (i > 0)
			{
				add(Box.createVerticalStrut(GAP));
			}
			add(stretch(row));
		}
	}

	/** Opção clicável: muda de cor com o mouse em cima e não deixa o clique abrir/fechar o cartão. */
	private void clickable(JPanel row, Color background, Runnable onClick)
	{
		row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		row.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					onClick.run();
				}
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARK_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				row.setBackground(background);
			}
		});
	}

	private int textWidth()
	{
		Insets insets = getInsets();
		int width = getWidth() > 0 ? getWidth() - insets.left - insets.right - 4 : DEFAULT_TEXT_WIDTH;
		return Math.max(60, width);
	}

	/**
	 * Quebra o texto nas palavras com a medida real da fonte. O "width" do HTML do Swing mede errado a
	 * fonte negrito do RuneScape e deixava a pergunta passar da borda.
	 */
	private String wrap(String text, Font font, int width)
	{
		FontMetrics metrics = getFontMetrics(font);
		StringBuilder html = new StringBuilder("<html>");
		String line = "";
		for (String word : (text != null ? text : "").trim().split("\\s+"))
		{
			String candidate = line.isEmpty() ? word : line + " " + word;
			if (!line.isEmpty() && metrics.stringWidth(candidate) > width)
			{
				html.append(CardPanel.escape(line)).append("<br>");
				line = word;
			}
			else
			{
				line = candidate;
			}
		}
		return html.append(CardPanel.escape(line)).append("</html>").toString();
	}

	/** Label com o texto quebrado na largura. */
	private JLabel wrapped(String text, Font font, Color color, int width)
	{
		return label(wrap(text, font, width), font, color);
	}

	private static JLabel label(String text, Font font, Color color)
	{
		JLabel label = new JLabel(text);
		label.setFont(font);
		label.setForeground(color);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	/** Linha que ocupa a largura toda no BoxLayout. */
	private static <T extends JComponent> T stretch(T component)
	{
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
		return component;
	}

	/** Barra da porcentagem. */
	private static final class Bar extends JComponent
	{
		private static final int HEIGHT = 6;
		private final float fraction;
		private final Color color;

		Bar(float fraction, Color color)
		{
			this.fraction = Math.max(0f, Math.min(1f, fraction));
			this.color = color;
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setPreferredSize(new Dimension(10, HEIGHT));
			setMaximumSize(new Dimension(Integer.MAX_VALUE, HEIGHT));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			g.setColor(ColorScheme.DARK_GRAY_COLOR);
			g.fillRect(0, 0, getWidth(), getHeight());
			g.setColor(color);
			g.fillRect(0, 0, Math.round(getWidth() * fraction), getHeight());
		}
	}
}
