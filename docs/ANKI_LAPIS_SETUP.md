# Lapis Setup for Tsukimi Cards

Tsukimi fills a few fields that the Lapis note type does not have, and it
switches Lapis' card type per card. This page lists the one-time changes in
Anki (AnkiDroid or desktop Anki). Desktop changes reach AnkiDroid through
AnkiWeb sync and the other way round.

In AnkiDroid all three parts are under **Manage note types → Lapis**:
**Fields**, and **Cards** (front template, back template, styling).

## 1. Fields

Add these fields to Lapis (names exactly as written):

- `Source`
- `SentenceTranslation`
- `OriginalSentence`
- `AINuance`
- `AIBreakdown`

Then in Tsukimi: **Settings → Anki → Fetch**. Fetch maps every field Tsukimi
knows, including `SentenceFurigana`, `SentenceAudio`, `Picture`,
`IsAudioCard` and `IsSentenceCard`.

## 2. Front template: audio card with only a play button

Lapis' audio card shows the sentence with the word blanked out next to the
audio. To keep only the audio, find this block:

```html
    {{#IsAudioCard}}
    <div id="audio">
        <div lang="ja" class="front-sentence">{{kanji:Sentence}}</div>
        <div>
```

and delete the third line, so it becomes:

```html
    {{#IsAudioCard}}
    <div id="audio">
        <div>
```

## 3. Back template

### Translation under the sentence

The back template shows the sentence in two places (`class="sentence"` and
`class="sentence-alt"`, Lapis picks one with its sentence position setting).
In **both**, find this line:

```html
            {{^SentenceFurigana}} {{furigana:Sentence}} {{/SentenceFurigana}}
```

and add this line directly below it:

```html
            {{#SentenceTranslation}}<div class="tsukimi-translation">{{SentenceTranslation}}</div>{{/SentenceTranslation}}
```

### AI fields, original sentence and source

Find the Misc. info block near the end of `<main>`:

```html
        {{#MiscInfo}}
        <details>
            <summary>Misc. info</summary>
            <div class="misc-info">
                === Details ===
                <br />
                {{MiscInfo}}
            </div>
        </details>
        {{/MiscInfo}}
```

and replace it with this block. All sections start closed, and the source
(episode and time, or book and chapter) sits inside Misc. info:

```html
        {{#AINuance}}
        <details>
            <summary>AI word nuance</summary>
            <div class="tsukimi-ai">{{AINuance}}</div>
        </details>
        {{/AINuance}}
        {{#AIBreakdown}}
        <details>
            <summary>AI sentence breakdown</summary>
            <div class="tsukimi-ai">{{AIBreakdown}}</div>
        </details>
        {{/AIBreakdown}}
        {{#OriginalSentence}}
        <details>
            <summary>Original sentence</summary>
            <div class="tsukimi-original" lang="ja">{{OriginalSentence}}</div>
        </details>
        {{/OriginalSentence}}
        <details class="tsukimi-misc">
            <summary>Misc. info</summary>
            {{#Source}}<div class="tsukimi-source">{{Source}}</div>{{/Source}}
            {{#MiscInfo}}
            <div class="misc-info">
                === Details ===
                <br />
                {{MiscInfo}}
            </div>
            {{/MiscInfo}}
        </details>
```

### Frequency badge

At the top of the back template, replace `{{FreqSort}}` with:

```html
            {{#FreqSort}}<span class="tsukimi-freq">頻度 {{FreqSort}}</span>{{/FreqSort}}
```

In the script, add `tsukimiFrequency();` on the line after
`formatFrequencyList();` inside `initialize()`, and add this function above
`// Initialize all functions!!!`. It colours the badge by rank (green up to
5000, orange up to 20000, red above), and tapping it shows every frequency
list, also on phones where there is no hover:

```js
    function tsukimiFrequency() {
        const badge = document.querySelector(".tsukimi-freq");
        const top = document.querySelector(".top-container");
        if (!badge || !top) return;
        const rank = parseInt(`{{text:FreqSort}}`, 10);
        if (!isNaN(rank)) badge.dataset.tier = rank <= 5000 ? "common" : rank <= 20000 ? "mid" : "rare";
        top.addEventListener("click", event => {
            event.stopPropagation();
            top.classList.toggle("freq-open");
        });
    }
```

## 4. Styling

Near the top of the styling, change `--mobile-sentence-position: "below";` to
`--mobile-sentence-position: "above";`, so phones also show the sentence
above the definition. Then add at the end of the styling:

```css
.tsukimi-translation {
    margin-top: 0.4em;
    font-size: 0.8em;
    opacity: 0.75;
}

.tsukimi-ai,
.tsukimi-original {
    margin: 0.4em 0 0.8em;
    font-size: 0.85em;
    line-height: 1.5;
    text-align: left;
}

.tsukimi-source {
    margin: 0.4em 0;
    font-size: 0.85em;
}

details.tsukimi-misc:not(:has(.tsukimi-source, .misc-info)) {
    display: none;
}

.tsukimi-freq {
    display: inline-block;
    padding: 0.1em 0.6em;
    border-radius: 1em;
    font-size: 1.1rem;
    font-weight: 600;
    color: var(--fg-color);
    background: rgba(127, 127, 127, 0.2);
    cursor: pointer;
}

.tsukimi-freq[data-tier="common"] { background: rgba(76, 175, 80, 0.35); }
.tsukimi-freq[data-tier="mid"] { background: rgba(255, 152, 0, 0.35); }
.tsukimi-freq[data-tier="rare"] { background: rgba(244, 67, 54, 0.3); }

.top-container.freq-open .freq-list-container {
    display: block;
}
```

## Card types

Tsukimi sets one of Lapis' card type switches per card:

- **Audio card** (`IsAudioCard`): Watch cards that keep their original line,
  so the card has the line's audio.
- **Sentence card** (`IsSentenceCard`): books, manga, and Watch cards whose
  sentence is an AI example sentence.

To change a card's type later, edit those two fields (an `x` switches a type
on, an empty field switches it off).
