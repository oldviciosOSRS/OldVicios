package com.oldvicios;

import java.util.Collections;
import java.util.List;

/** Votação do topo da aba Eventos, como o backend devolve (GET /v1/plugin/poll). */
class Poll
{
	int id;
	String question;
	List<Option> options;
	/** ISO-8601. Quando encerra (ou quando encerrou, se a staff encerrou antes). */
	String endsAt;
	boolean closed;
	int totalVotes;
	/** Índice da opção em que este jogador votou; null se ainda não votou. */
	Integer myVote;

	static final class Option
	{
		String text;
		/** null enquanto o jogador não votou e a votação está aberta (o resultado fica escondido). */
		Integer votes;
	}

	List<Option> options()
	{
		return options != null ? options : Collections.emptyList();
	}

	/** O jogador pode ver o resultado: já votou ou a votação encerrou. */
	boolean showsResults()
	{
		return closed || myVote != null;
	}

	int[] votes()
	{
		List<Option> list = options();
		int[] votes = new int[list.size()];
		for (int i = 0; i < votes.length; i++)
		{
			Integer v = list.get(i).votes;
			votes[i] = v != null ? v : 0;
		}
		return votes;
	}

	/** Resposta do /poll e do voto: a votação (ou null) e a diferença entre o relógio do servidor e o do PC. */
	static final class Snapshot
	{
		final Poll poll;
		final long clockOffsetMs;

		Snapshot(Poll poll, long clockOffsetMs)
		{
			this.poll = poll;
			this.clockOffsetMs = clockOffsetMs;
		}
	}
}
