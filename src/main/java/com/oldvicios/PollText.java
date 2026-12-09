package com.oldvicios;

import java.util.ArrayList;
import java.util.List;

/** Textos e contas da votação. Iguais aos do painel da staff (lib/pollFormat.ts). */
final class PollText
{
	private static final long MINUTE = 60_000L;
	private static final long HOUR = 60 * MINUTE;
	private static final long DAY = 24 * HOUR;

	private PollText()
	{
	}

	/** "2d e 5h", "1d", "23h", "40min". Arredonda para baixo; abaixo de 1 min mostra "1min". */
	static String remaining(long ms)
	{
		if (ms >= DAY)
		{
			long days = ms / DAY;
			long hours = (ms % DAY) / HOUR;
			return hours > 0 ? days + "d e " + hours + "h" : days + "d";
		}
		if (ms >= HOUR)
		{
			return ms / HOUR + "h";
		}
		return Math.max(1, ms / MINUTE) + "min";
	}

	static String votesLabel(int total)
	{
		return total == 1 ? "1 voto" : total + " votos";
	}

	/** Porcentagem inteira de cada opção (0 quando ninguém votou). */
	static int[] percentages(int[] votes)
	{
		int total = 0;
		for (int v : votes)
		{
			total += v;
		}
		int[] percent = new int[votes.length];
		for (int i = 0; i < votes.length; i++)
		{
			percent[i] = total > 0 ? Math.round(votes[i] * 100f / total) : 0;
		}
		return percent;
	}

	/** Índices das opções com mais votos (vazio se ninguém votou). */
	static List<Integer> winners(int[] votes)
	{
		int max = 0;
		for (int v : votes)
		{
			max = Math.max(max, v);
		}
		List<Integer> winners = new ArrayList<>();
		for (int i = 0; max > 0 && i < votes.length; i++)
		{
			if (votes[i] == max)
			{
				winners.add(i);
			}
		}
		return winners;
	}

	/** Linha do resultado no cartão minimizado: "Venceu: X (40%)", "Empate: A e B" ou "Encerrada sem votos". */
	static String result(List<String> options, int[] votes)
	{
		List<Integer> winners = winners(votes);
		if (winners.isEmpty())
		{
			return "Encerrada sem votos";
		}
		if (winners.size() == 1)
		{
			int i = winners.get(0);
			return "Venceu: " + options.get(i) + " (" + percentages(votes)[i] + "%)";
		}
		StringBuilder text = new StringBuilder("Empate: ");
		for (int k = 0; k < winners.size(); k++)
		{
			if (k > 0)
			{
				text.append(k == winners.size() - 1 ? " e " : ", ");
			}
			text.append(options.get(winners.get(k)));
		}
		return text.toString();
	}
}
