package com.oldvicios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class PollTextTest
{
	private static final long MIN = 60_000L;
	private static final long HOUR = 60 * MIN;
	private static final long DAY = 24 * HOUR;

	@Test
	public void remainingShortensDaysAndHours()
	{
		assertEquals("2d e 5h", PollText.remaining(2 * DAY + 5 * HOUR + 30 * MIN));
		assertEquals("1d", PollText.remaining(DAY));
		assertEquals("1d", PollText.remaining(DAY + 59 * MIN));
		assertEquals("23h", PollText.remaining(23 * HOUR + 59 * MIN));
		assertEquals("1h", PollText.remaining(HOUR));
		assertEquals("40min", PollText.remaining(40 * MIN));
		assertEquals("1min", PollText.remaining(20_000));
	}

	@Test
	public void percentagesAndWinners()
	{
		assertArrayEquals(new int[]{40, 25, 20, 10, 5}, PollText.percentages(new int[]{8, 5, 4, 2, 1}));
		assertArrayEquals(new int[]{0, 0}, PollText.percentages(new int[]{0, 0}));
		assertEquals(Arrays.asList(0, 2), PollText.winners(new int[]{8, 5, 8}));
		assertEquals(Collections.emptyList(), PollText.winners(new int[]{0, 0}));
		assertEquals("1 voto", PollText.votesLabel(1));
		assertEquals("20 votos", PollText.votesLabel(20));
	}

	@Test
	public void resultLine()
	{
		List<String> options = Arrays.asList("Bingo de drops", "Corrida de 99", "Mass de ToB");
		assertEquals("Venceu: Bingo de drops (40%)", PollText.result(options, new int[]{8, 7, 5}));
		assertEquals("Empate: Bingo de drops e Corrida de 99", PollText.result(options, new int[]{5, 5, 1}));
		assertEquals("Empate: Bingo de drops, Corrida de 99 e Mass de ToB", PollText.result(options, new int[]{3, 3, 3}));
		assertEquals("Encerrada sem votos", PollText.result(options, new int[]{0, 0, 0}));
	}
}
