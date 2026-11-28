package io.github.anshulsonone.scorer.demo;

import io.github.anshulsonone.scorer.pipeline.Article;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Published corpus and sample submissions. All text is written for this demo. */
public final class Samples {

    private Samples() {
    }

    public static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    public record Sample(String id, String label, String description, String title, String authorId,
                         String authorName, String text) {
    }

    public static List<Article> corpus() {
        return List.of(
                new Article("a-tiny-forests", "Why Cities Are Planting Tiny Forests", "u-priya", "Priya Raman",
                        NOW.minus(40, ChronoUnit.DAYS), """
                        A tiny forest is roughly the size of a tennis court, yet it can hold more than six hundred young trees. The idea comes from the Japanese botanist Akira Miyawaki, who noticed that the oldest and healthiest woods in Japan grew around temples and shrines, where nobody had cleared the native species for centuries.

                        The method is surprisingly simple. Volunteers dig out compacted soil, mix in compost and straw, and plant three saplings per square metre using only species that would grow there naturally. Packed that tightly, the trees compete for light and shoot upward several times faster than a conventional plantation would.

                        After about three years the forest needs no watering or weeding at all. Leaf litter builds a spongy floor that holds rainwater, and the canopy can cool the surrounding street by a few degrees on a hot afternoon. Birds and insects arrive long before the planners expected them to."""),
                new Article("a-sourdough", "How a Sourdough Starter Actually Works", "u-lena", "Lena Okafor",
                        NOW.minus(12, ChronoUnit.DAYS), """
                        A sourdough starter is a living colony of wild yeast and lactic acid bacteria that has settled into a jar of flour and water. The yeast produces the carbon dioxide that makes bread rise, while the bacteria produce the acids that give sourdough its tang and help it keep for days.

                        Feeding a starter is really a form of selection. Every time you discard half and add fresh flour, the microbes that grow fastest in that environment take over a larger share of the jar, and after a week or two the colony becomes stable enough to bake with.

                        Temperature changes everything. A warm kitchen favours the yeast and gives a milder loaf, while a cool one gives the bacteria more time and a much sharper flavour."""),
                new Article("a-notebook", "The Quiet Comeback of the Paper Notebook", "u-marco", "Marco Bellini",
                        NOW.minus(25, ChronoUnit.DAYS), """
                        Sales of paper notebooks have grown every year for most of the last decade, which is strange for a product that every productivity app promised to replace. Students, engineers and novelists keep returning to the same thing: a pen, a page and nothing that buzzes.

                        Part of the appeal is friction. Writing by hand is slow enough that you have to decide what matters before you write it down, and that small act of choosing seems to help people remember.

                        The other part is permanence. A file can vanish when a company shuts down a service, but a notebook on a shelf will still be readable in fifty years, coffee stains and all.""")
        );
    }

    public static List<Sample> samples() {
        return List.of(
                new Sample("human", "Personal essay", "Specific, first-hand and uneven in rhythm, the way people write.",
                        "The Winter I Learned to Fix Bikes", "u-you", "You", """
                        In January 2024 my bike's rear derailleur snapped two kilometres from home, in sleet. I walked it back, furious, and decided I was done paying a shop forty dollars every time something clicked.

                        The first repair took me three hours. I watched one video four times, lost a tiny spring under the radiator and found it again in March. But the gears shifted. I remember standing in the hallway clicking through all eight of them like an idiot.

                        By spring I had replaced two chains, trued a wheel badly and then properly, and taught my neighbour how to patch a tube. None of it is hard. Most of it is patience, a cheap stand and being willing to get grease on the kitchen floor.

                        My advice? Buy the one tool you need for the job in front of you, not the kit. You'll learn faster and waste less."""),
                new Sample("ai-filler", "Generic AI-style filler", "Stock transitions and evenly paced sentences. Flagged as AI-written, but original, so it isn't penalised.",
                        "The Importance of Time Management", "u-you", "You", """
                        In today's fast-paced world, time management plays a crucial role in achieving success. It is important to note that effective planning can significantly improve productivity. Moreover, individuals who manage their time well often experience reduced stress levels.

                        Furthermore, setting clear goals is a pivotal step in the process. Additionally, breaking large tasks into smaller steps can help people navigate the complexities of their daily responsibilities. On the other hand, procrastination can hinder progress in many ways.

                        In the realm of modern work, technology offers seamless tools to foster better habits. It is worth noting that digital calendars can help unlock the potential of every team. Overall, these strategies form a solid foundation for growth.

                        In conclusion, time management is a testament to discipline and focus. By harnessing the power of planning, anyone can thrive in an ever-evolving landscape."""),
                new Sample("ai-rewrite", "AI rewrite of someone's article", "An AI-style paraphrase of Lena's sourdough article: low originality + AI-flagged triggers the authenticity penalty.",
                        "Understanding the Science of Sourdough Starters", "u-you", "You", """
                        A sourdough starter is a living colony of wild yeast and lactic acid bacteria that settles into a jar of flour and water. Moreover, the yeast produces carbon dioxide that makes bread rise, while the bacteria produce acids that give sourdough its tang.

                        Furthermore, feeding a starter is a form of selection. Every time you discard half and add fresh flour, the microbes that grow fastest take over a larger share of the jar. Additionally, after a week or two the colony becomes stable enough to bake with.

                        It is important to note that temperature plays a crucial role. A warm kitchen favours the yeast and gives a milder loaf. On the other hand, a cool kitchen gives the bacteria more time and a sharper flavour.

                        In conclusion, understanding your starter is a testament to the pivotal science of baking."""),
                new Sample("spam", "Promotional spam", "Caps, links, promo phrases and keyword stuffing. Rejected.",
                        "BEST Notebooks DEAL", "u-spam", "Deals", """
                        BUY NOW!!! The BEST notebooks at the BEST PRICE. Notebooks notebooks notebooks, cheap notebooks, discount notebooks, notebooks for sale. CLICK HERE https://deals.example/notebooks https://deals.example/sale https://deals.example/now

                        LIMITED TIME special offer: 70% off all notebooks!!! Free shipping, guaranteed lowest price $$$ $5 $10 $15 $20. Act now, don't miss it, order today, sign up now for notebooks."""),
                new Sample("wall", "Wall of text", "One huge paragraph with run-on sentences and small errors. Passes, but low enough to get an improvement report.",
                        "my thoughts on remote work", "u-you", "You", """
                        remote work has changed a lot of things for a lot of people and i think that it is mostly good but there are also some downsides that people dont always talk about because when you work from home you dont have the same kind of separation between your work life and your home life and that can make it hard to switch off at the end of the day and also you might feel lonely if you live alone and dont see your coworkers very often. but on the other side you save a lot of time not commuting and you can have lunch with your family and you can set up your desk the the way you like it and that is really nice and i think most people would not want to go back to the office five days a week even if their boss asked them to which a lot of bosses are now doing"""),
                new Sample("near-dup", "Near-duplicate", "Priya's tiny-forests article with a few words swapped. Embedding cosine is above 0.92, so the pipeline stops.",
                        "Tiny Forests in the City", "u-you", "You", """
                        A tiny forest is about the size of a tennis court, yet it can hold more than six hundred young trees. The idea comes from the Japanese botanist Akira Miyawaki, who noticed that the oldest and healthiest woods in Japan grew around temples and shrines, where nobody had cleared the native species for centuries.

                        The method is very simple. Volunteers dig out compacted soil, mix in compost and straw, and plant three saplings per square metre using only species that would grow there naturally. Packed so tightly, the trees compete for light and shoot upward several times faster than a normal plantation would.

                        After roughly three years the forest needs no watering or weeding at all. Leaf litter builds a spongy floor that holds rainwater, and the canopy can cool the surrounding street by a few degrees on a hot afternoon. Birds and insects arrive long before planners expected them to."""),
                new Sample("own-dup", "Resubmitting your own article", "Marco submits his published notebook article again. Not plagiarism, but it can't go up twice.",
                        "The Quiet Comeback of the Paper Notebook", "u-marco", "Marco Bellini", """
                        Sales of paper notebooks have grown every year for most of the last decade, which is strange for a product that every productivity app promised to replace. Students, engineers and novelists keep returning to the same thing: a pen, a page and nothing that buzzes.

                        Part of the appeal is friction. Writing by hand is slow enough that you have to decide what matters before you write it down, and that small act of choosing seems to help people remember.

                        The other part is permanence. A file can vanish when a company shuts down a service, but a notebook on a shelf will still be readable in fifty years, coffee stains and all.""")
        );
    }
}
