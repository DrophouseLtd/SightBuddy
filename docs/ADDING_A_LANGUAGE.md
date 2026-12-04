# Adding a language to Sight Buddy

Sight Buddy is in English, Finnish and Polish. Every language after these
comes from someone who speaks it. This guide is the whole job: what to write,
where it goes, and how the tests tell you what is still missing.

Most of a language is translation. Code is a few short files, all in the same
shape as the languages already there, so you can copy one and change it.

## Before you start

1. **Say which language you are taking** in
   [issue #11](../../../issues/11), so two people don't translate the same one.
2. **Check what the language needs from the phone.** A language works best when
   all of these do:
   - **A voice.** The phone needs a text-to-speech voice for it (Google's
     speech services have most languages). Without one, the app tells the
     user how to add it.
   - **Text in pictures.** Text recognition (ML Kit, on the phone) reads Latin
     script today. Chinese, Devanagari (Hindi), Japanese and Korean have their
     own recognisers, which the app would have to add; Arabic script has none
     yet. Say in the issue if your language needs one.
   - **Right to left** (Arabic, Hebrew, Persian): the app mirrors its layout,
     but every screen needs checking with TalkBack.
   - **AI on the phone.** The on-phone models (Whisper for speech, Gemma for
     answers) are English only. In other languages, speech goes to the phone's
     own recogniser, and AI answers come from the user's own API key.
3. Latin-script languages are the easiest start: Indonesian and Turkish, say.

## What a language is

| What | Where | Example |
|---|---|---|
| Screen text, help, TalkBack labels, spoken messages | `app/src/main/res/values-xx/strings.xml` | `values-pl/strings.xml` |
| Its language pack | `app/src/main/java/com/example/sightbuddy/core/language/XxxLanguage.kt` | `PolishLanguage.kt` |
| Find objects' 80 object names, and the forms people say | `app/src/main/java/com/example/sightbuddy/features/vision/CocoXxx.kt` | `CocoPolish.kt` |
| The list of languages | `Languages.ALL` in `core/language/LanguagePack.kt` | one line |
| Its tag in the build | `localeFilters` in `app/build.gradle.kts` | `"pl"` |
| Its plural forms, for the test | `PLURAL_FORMS` in `EveryLanguageIsCompleteTest.kt` | one line |

`xx` is the language's code as Android names its folders: `tr` for Turkish,
`id` for Indonesian, `zh-rCN` for Chinese as written in mainland China.

The AI's instructions need nothing from you. They are in English, and the
pack's English name ("Turkish") tells the AI to answer in your language.

## Step by step

1. **Strings.** Copy `values/strings.xml` to `values-xx/strings.xml` and
   translate every string.
   - Keep every placeholder exactly: `%1$s`, `%2$d`. You may move them in
     the sentence, but don't drop or renumber them.
   - **Don't write what TalkBack already says**: "button", "double tap to
     activate", "selected", "checked" and the like. Users would hear it twice.
   - Plurals (`<plurals>`) need the forms your language uses (the Unicode CLDR
     plural rules: Polish has one, few, many and other; Turkish one and
     other).
   - Add your language's own name in `values/strings.xml`
     (`language_turkish` = "Türkçe") and its English name
     (`language_name_turkish` = "Turkish"). The other languages need that
     name too.
2. **Object names.** Copy `CocoPolish.kt` to `CocoXxx.kt`.
   - Give each of the 80 objects its everyday name.
   - Add the forms people say: other forms of the word ("cups" for "cup";
     in a language with cases, each case people use, such as Polish "kubka"
     for "kubek") and common synonyms ("mug" for a cup). Find objects matches
     what the user said against these.
   - Names spelled as in English ("pizza") go in `sameAsEnglish`: every other
     object needs its own name.
   - `needsWord` is for a name that alone means something else: "mouse" can
     be the animal, so the computer mouse can require the word "computer"
     as well. Polish does this with "mysz".
   - `asksWhenTwoNamed`: whether two objects in one phrase should make the
     app ask which one.
3. **Language pack.** Copy `PolishLanguage.kt` to `XxxLanguage.kt`: the code,
   the English name, the two name strings, your `CocoXxx`, and
   `readOriginal`, the words for "read original" (a Text chat command that
   reads the scan as it was captured). `madeUpSpeech` lists lines that speech
   recognition is known to invent from silence in your language; leave it
   empty if you know none. Add the pack to `Languages.ALL`.
4. **Build.** Add the tag to `localeFilters` in `app/build.gradle.kts`, and
   the plural forms to `PLURAL_FORMS`.
5. **Run the tests.**
   ```bash
   ./gradlew testDevDebugUnitTest lintDevDebug assembleDevDebug
   ```
   `EveryLanguageIsCompleteTest` names what is missing: strings, placeholders,
   plural forms, object names, a name that doesn't find its object, the build
   tag. Fix until it passes.
6. **Read it through,** ideally by ear: install the debug APK, choose your
   language in Settings → App language, and go through every screen with
   TalkBack. We check the translation too, with AI, and may ask questions.
7. **Test it on your phone** with the features you can: Find objects with a
   spoken object name, Text chat, and with an API key, Image chat (the answer
   should come in your language). Say in the pull request what you heard.

## What happens next

When the pull request is accepted, we bring it into the development
repository as one commit in your name, merge it here, and it ships in the
next release. Each app language ships with its privacy policy and terms of
use in that language: we have those translated, and the language goes out
once its pages are live.

Your translation is licensed under the project's [MIT licence](../LICENSE),
like every contribution.
