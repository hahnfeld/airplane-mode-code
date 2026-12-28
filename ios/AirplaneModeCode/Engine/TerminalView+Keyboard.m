// TerminalView's key handling: typed text and hardware keys, in the order they were pressed.
#import "TerminalView+Private.h"
#include <ctype.h>
#include <string.h>

@interface AOKInputSlot : NSObject
// The bytes this press produced, or nil while they are still in flight.
@property (nonatomic) NSData *payload;
// What the press would type, used to tell this press's key command apart from
// a repeat of some other key arriving in the same handful of milliseconds.
@property (nonatomic, copy) NSString *input;
@end
@implementation AOKInputSlot
@end

// The keys Ctrl combines with, claimed as Ctrl chords.
static const char *controlKeys = "abcdefghijklmnopqrstuvwxyz@^26-=[]\\ ";
// The vi movement keys, which repeat while held (see -startKeyRepeatForPresses:).
static const char *viRepeatKeys = "hjkl";

@implementation TerminalView (Keyboard)

#pragma mark Keyboard input ordering

// The keyboard reaches the tty by two routes with different latencies. A
// UIKeyCommand is dispatched straight off the key event -- measured 0.3 ms
// after the press -- while an ordinary printable character arrives at
// -insertText: through UIKit's text-input pipeline, measured ~5 ms after the
// press (25 ms for the first keystroke after an idle spell, and further behind
// once that pipeline has a backlog). Left alone, a key command (an arrow, Tab,
// Esc, a function key, a Ctrl chord) could overtake text typed before it.
//
// -pressesBegan: sees every hardware key, in the order the user pressed them,
// before either route runs, so it is the one place that knows the true order.
// Each press that can produce input reserves a slot; whichever route produces
// the bytes fills that press's slot; slots are emitted strictly from the front.
// A lone keystroke -- overwhelmingly the common case -- fills the only slot and
// flushes with no added latency, and input with no press behind it (the
// on-screen keyboard, paste, the arrow bar, key repeat) has no slot to wait
// behind and goes straight out.
//
// Two invariants hold this together. Every submission is emitted exactly once:
// a slot is filled by one submission and removed when emitted, and a filled
// slot is always drained -- by the flush after every fill, by the timeout
// below, or by -discardPendingInput. And every uncertain case degrades to
// sending immediately, so a mis-identified slot can only fail to improve the
// ordering, not lose or duplicate a keystroke.

// How long a reservation may hold the queue before it is written off. It has to
// clear the worst text-path latency (25 ms, cold) by a wide margin, because
// giving up early is what reintroduces the reordering. It only costs anything
// when a press produces no input at all -- a chord that belongs to another
// responder, a keystroke swallowed into an IME composition.
static const NSTimeInterval kPendingInputTimeout = 0.075;

- (AOKInputSlot *)reserveInputSlotForInput:(NSString *)input {
    if (self.pendingInput == nil)
        self.pendingInput = [NSMutableArray new];
    AOKInputSlot *slot = [AOKInputSlot new];
    slot.input = input;
    [self.pendingInput addObject:slot];
    [self armPendingInputTimeout];
    return slot;
}

- (void)armPendingInputTimeout {
    if (self.pendingInputTimeout != nil)
        return;
    __weak typeof(self) weakSelf = self;
    NSTimer *timer = [NSTimer timerWithTimeInterval:kPendingInputTimeout repeats:NO block:^(NSTimer *t) {
        typeof(self) strongSelf = weakSelf;
        strongSelf.pendingInputTimeout = nil;
        // Write off the reservations at the front that never produced anything,
        // and let whatever queued up behind them through.
        while (strongSelf.pendingInput.count > 0 && ((AOKInputSlot *) strongSelf.pendingInput.firstObject).payload == nil)
            [strongSelf.pendingInput removeObjectAtIndex:0];
        [strongSelf flushPendingInput];
    }];
    [NSRunLoop.mainRunLoop addTimer:timer forMode:NSRunLoopCommonModes];
    self.pendingInputTimeout = timer;
}

- (void)cancelPendingInputTimeout {
    [self.pendingInputTimeout invalidate];
    self.pendingInputTimeout = nil;
}

- (void)flushPendingInput {
    while (self.pendingInput.count > 0) {
        AOKInputSlot *head = self.pendingInput.firstObject;
        if (head.payload == nil)
            break;
        [self.pendingInput removeObjectAtIndex:0];
        if (head.payload.length > 0)
            [self.terminal sendInput:head.payload];
    }
    if (self.pendingInput.count == 0)
        [self cancelPendingInputTimeout];
    else
        [self armPendingInputTimeout];
}

- (void)discardPendingInput {
    NSMutableArray *kept = [NSMutableArray new];
    for (AOKInputSlot *slot in self.pendingInput)
        if (slot.payload != nil)
            [kept addObject:slot];
    self.pendingInput = kept;
    self.keyEventSlot = nil;
    [self flushPendingInput];
}

// Every byte the keyboard produces leaves through here.
- (void)submitInput:(NSData *)data {
    if (data == nil)
        return;
    AOKInputSlot *slot = nil;
    if (self.immediateKeyInputDepth > 0) {
        // Produced synchronously by the key event being dispatched right now,
        // so it belongs to that press's reservation and to no other. A key
        // repeat arrives here with no press behind it and no slot claimed, and
        // goes straight out.
        slot = self.keyEventSlot;
        self.keyEventSlot = nil;
    } else {
        // Came back through the text pipeline, so it belongs to the oldest
        // press still waiting for its bytes.
        for (AOKInputSlot *candidate in self.pendingInput) {
            if (candidate.payload == nil) {
                slot = candidate;
                break;
            }
        }
        if (slot == self.keyEventSlot)
            self.keyEventSlot = nil;
    }
    if (slot == nil || slot.payload != nil) {
        if (data.length > 0)
            [self.terminal sendInput:data];
        return;
    }
    slot.payload = data;
    [self flushPendingInput];
}

#pragma mark Keyboard Input

// UIKeyInput: implementing these makes a keyboard pop up when this view is first responder.

- (void)insertText:(NSString *)text {
    if (self.composition != nil)
        [self setComposition:nil selection:NSMakeRange(0, 0)];
    if (text == nil)
        return;

    if (self.controlKey.highlighted)
        self.controlKey.selected = YES;
    if (self.controlKey.selected) {
        if (!self.controlKey.highlighted)
            self.controlKey.selected = NO;
        // ASCII only: insertControlChar: takes a char, and a committed 中
        // (U+4E2D) truncated to one would arrive as Ctrl-M.
        if (text.length == 1 && [text characterAtIndex:0] < 0x80)
            return [self insertControlChar:[text characterAtIndex:0]];
    }

    text = [text stringByReplacingOccurrencesOfString:@"\n" withString:@"\r"];
    NSData *data = [text dataUsingEncoding:NSUTF8StringEncoding];
    [self submitInput:data];
}

- (void)insertRawText:(NSString *)text {
    NSData *data = [text dataUsingEncoding:NSUTF8StringEncoding];
    [self submitInput:data];
}

- (void)insertControlChar:(char)ch {
    if (strchr(controlKeys, ch) != NULL) {
        if (ch == ' ') ch = '\0';
        if (ch == '2') ch = '@';
        if (ch == '6') ch = '^';
        if (ch != '\0')
            ch = toupper(ch) ^ 0x40;
        [self submitInput:[NSData dataWithBytes:&ch length:1]];
    }
}


- (void)deleteBackward {
    [self insertText:@"\x7f"];
}

- (BOOL)hasText {
    return YES; // it's always ok to send a "delete"
}

#pragma mark Hardware Keyboard

- (void)handleKeyCommand:(UIKeyCommand *)command {
    // Everything this produces comes straight off the key event being
    // dispatched now, so it takes the reservation -pressesBegan: just made for
    // that press -- but only if the reservation really is this key's. UIKit
    // repeats a held key by calling here again with no press in between, and
    // that repeat must not take a reservation belonging to a key someone typed
    // a millisecond ago. If it does not match, drop the claim and let this go
    // straight out.
    NSString *owner = self.keyEventSlot.input;
    if (owner == nil || command.input == nil ||
        [owner caseInsensitiveCompare:command.input] != NSOrderedSame)
        self.keyEventSlot = nil;
    self.immediateKeyInputDepth++;
    [self dispatchKeyCommand:command];
    self.immediateKeyInputDepth--;
}

- (void)dispatchKeyCommand:(UIKeyCommand *)command {
    NSString *key = command.input;
    if (command.propertyList != nil) {
        [self insertRawText:command.propertyList];
        return;
    }
    if (command.modifierFlags == 0) {
        if ([key isEqualToString:UIKeyInputEscape])
            key = @"\x1b";
        else if ([key isEqualToString:UIKeyInputUpArrow])
            key = [self.terminal arrow:'A'];
        else if ([key isEqualToString:UIKeyInputDownArrow])
            key = [self.terminal arrow:'B'];
        else if ([key isEqualToString:UIKeyInputLeftArrow])
            key = [self.terminal arrow:'D'];
        else if ([key isEqualToString:UIKeyInputRightArrow])
            key = [self.terminal arrow:'C'];
        [self insertText:key];
    } else if (command.modifierFlags & UIKeyModifierShift) {
        [self insertText:[key uppercaseString]];
    } else if (command.modifierFlags & UIKeyModifierAlternate) {
        [self insertText:[@"\x1b" stringByAppendingString:key]];
    } else if (command.modifierFlags & UIKeyModifierControl) {
        if (key.length == 0)
            return;
        if ([key isEqualToString:@"2"])
            key = @"@";
        else if ([key isEqualToString:@"6"])
            key = @"^";
        else if ([key isEqualToString:@"-"])
            key = @"_";
        [self insertControlChar:[key characterAtIndex:0]];
    }
}

- (NSArray<UIKeyCommand *> *)keyCommands {
    NSArray<UIKeyCommand *> *commands = [self allKeyCommands];
    // While a composition is open, the arrows, Return, Esc, Tab and the rest
    // belong to the input method: they pick a candidate, commit the pinyin or
    // cancel it. Claimed here (with priority over system behaviour) they would
    // go to the guest as escape sequences instead and leave the composition
    // stuck. Command and Control chords are never the IME's, so they stay.
    if (self.composition != nil) {
        NSPredicate *chords = [NSPredicate predicateWithBlock:^BOOL(UIKeyCommand *command, NSDictionary *bindings) {
            return (command.modifierFlags & (UIKeyModifierCommand | UIKeyModifierControl)) != 0;
        }];
        return [commands filteredArrayUsingPredicate:chords];
    }
    return commands;
}

- (NSArray<UIKeyCommand *> *)allKeyCommands {
    if (_keyCommands != nil)
        return _keyCommands;
    _keyCommands = [NSMutableArray new];
    [self addKeys:controlKeys withModifiers:UIKeyModifierControl];

    [self addFunctionKey:UIKeyInputUpArrow withName:@"Up" withNormalEscapeSequence:@"\x1b[A" withShiftEscapeSequence:@"\x1b[1;2A" withControlEscapeSequence:@"\x1b[1;5A" withAltEscapeSequence:@"\x1b[1;3A"];
    [self addFunctionKey:UIKeyInputDownArrow withName:@"Down" withNormalEscapeSequence:@"\x1b[B" withShiftEscapeSequence:@"\x1b[1;2B" withControlEscapeSequence:@"\x1b[1;5B" withAltEscapeSequence:@"\x1b[1;3B"];
    [self addFunctionKey:UIKeyInputRightArrow withName:@"Right" withNormalEscapeSequence:@"\x1b[C" withShiftEscapeSequence:@"\x1b[1;2C" withControlEscapeSequence:@"\x1b[1;5C" withAltEscapeSequence:@"\x1b[1;3C"];
    [self addFunctionKey:UIKeyInputLeftArrow withName:@"Left" withNormalEscapeSequence:@"\x1b[D" withShiftEscapeSequence:@"\x1b[1;2D" withControlEscapeSequence:@"\x1b[1;5D" withAltEscapeSequence:@"\x1b[1;3D"];
    [self addFunctionKey:@"\t" withName:@"Tab" withNormalEscapeSequence:@"\t" withShiftEscapeSequence:@"\x1b[Z" withControlEscapeSequence:NULL withAltEscapeSequence:@"\x1b\t"];

    [self addFunctionKey:UIKeyInputEscape withName:@"Esc" withNormalEscapeSequence:@"\x1b" withShiftEscapeSequence:NULL withControlEscapeSequence:NULL withAltEscapeSequence:NULL];
    // Navigation keys. Insert has no UIKeyInput constant: -pressesBegan: handles it. Forward
    // delete isn't claimed: claiming UIKeyInputDelete breaks the Del key.
    [self addFunctionKey:UIKeyInputPageUp withName:@"PgUp" withNormalEscapeSequence:@"\x1b[5~" withShiftEscapeSequence:@"\x1b[5;2~" withControlEscapeSequence:@"\x1b[5;5~" withAltEscapeSequence:@"\x1b[5;3~"];
    [self addFunctionKey:UIKeyInputPageDown withName:@"PgDn" withNormalEscapeSequence:@"\x1b[6~" withShiftEscapeSequence:@"\x1b[6;2~" withControlEscapeSequence:@"\x1b[6;5~" withAltEscapeSequence:@"\x1b[6;3~"];
    [self addFunctionKey:UIKeyInputHome withName:@"Home" withNormalEscapeSequence:@"\x1bOH" withShiftEscapeSequence:@"\x1b[1;2H" withControlEscapeSequence:@"\x1b[1;5H" withAltEscapeSequence:@"\x1b[1;3H"];
    [self addFunctionKey:UIKeyInputEnd withName:@"End" withNormalEscapeSequence:@"\x1bOF" withShiftEscapeSequence:@"\x1b[1;2F" withControlEscapeSequence:@"\x1b[1;5F" withAltEscapeSequence:@"\x1b[1;3F"];
    // Function keys
    [self addFunctionKey:UIKeyInputF1 withName:@"F1" withNormalEscapeSequence:@"\x1bOP" withShiftEscapeSequence:@"\x1b[1;2P" withControlEscapeSequence:@"\x1b[1;5P" withAltEscapeSequence:@"\x1bO3P"];
    [self addFunctionKey:UIKeyInputF2 withName:@"F2" withNormalEscapeSequence:@"\x1bOQ" withShiftEscapeSequence:@"\x1b[1;2Q" withControlEscapeSequence:@"\x1b[1;5Q" withAltEscapeSequence:@"\x1bO3Q"];
    [self addFunctionKey:UIKeyInputF3 withName:@"F3" withNormalEscapeSequence:@"\x1bOR" withShiftEscapeSequence:@"\x1b[1;2R" withControlEscapeSequence:@"\x1b[1;5R" withAltEscapeSequence:@"\x1bO3R"];
    [self addFunctionKey:UIKeyInputF4 withName:@"F4" withNormalEscapeSequence:@"\x1bOS" withShiftEscapeSequence:@"\x1b[1;2S" withControlEscapeSequence:@"\x1b[1;5S" withAltEscapeSequence:@"\x1bO3S"];
    [self addFunctionKey:UIKeyInputF5 withName:@"F5" withNormalEscapeSequence:@"\x1b[15~" withShiftEscapeSequence:@"\x1b[15;2~" withControlEscapeSequence:@"\x1b[15;5~" withAltEscapeSequence:@"\x1b[15;3~"];
    // Yes, @"\x1b[16~" is missing; it is meant to be
    [self addFunctionKey:UIKeyInputF6 withName:@"F6" withNormalEscapeSequence:@"\x1b[17~" withShiftEscapeSequence:@"\x1b[17;2~" withControlEscapeSequence:@"\x1b[17;5~" withAltEscapeSequence:@"\x1b[17;3~"];
    [self addFunctionKey:UIKeyInputF7 withName:@"F7" withNormalEscapeSequence:@"\x1b[18~" withShiftEscapeSequence:@"\x1b[18;2~" withControlEscapeSequence:@"\x1b[18;5~" withAltEscapeSequence:@"\x1b[18;3~"];
    [self addFunctionKey:UIKeyInputF8 withName:@"F8" withNormalEscapeSequence:@"\x1b[19~" withShiftEscapeSequence:@"\x1b[19;2~" withControlEscapeSequence:@"\x1b[19;5~" withAltEscapeSequence:@"\x1b[19;3~"];
    [self addFunctionKey:UIKeyInputF9 withName:@"F9" withNormalEscapeSequence:@"\x1b[20~" withShiftEscapeSequence:@"\x1b[20;2~" withControlEscapeSequence:@"\x1b[20;5~" withAltEscapeSequence:@"\x1b[20;3~"];
    [self addFunctionKey:UIKeyInputF10 withName:@"F10" withNormalEscapeSequence:@"\x1b[21~" withShiftEscapeSequence:@"\x1b[21;2~" withControlEscapeSequence:@"\x1b[21;5~" withAltEscapeSequence:@"\x1b[21;3~"];
    // Yes, @"\x1b[22~" is missing; it is meant to be
    [self addFunctionKey:UIKeyInputF11 withName:@"F11" withNormalEscapeSequence:@"\x1b[23~" withShiftEscapeSequence:@"\x1b[23;2~" withControlEscapeSequence:@"\x1b[23;5~" withAltEscapeSequence:@"\x1b[23;3~"];
    [self addFunctionKey:UIKeyInputF12 withName:@"F12" withNormalEscapeSequence:@"\x1b[24~" withShiftEscapeSequence:@"\x1b[24;2~" withControlEscapeSequence:@"\x1b[24;5~" withAltEscapeSequence:@"\x1b[24;3~"];
    [_keyCommands addObject:[UIKeyCommand commandWithTitle:@"Clear Scrollback" image:nil action:@selector(clearScrollback:)
                                                     input:@"k" modifierFlags:UIKeyModifierCommand | UIKeyModifierShift
                                              propertyList:nil]];

    return _keyCommands;
}

- (void)addKeys:(const char *)keys withModifiers:(UIKeyModifierFlags)modifiers {
    for (size_t i = 0; keys[i] != '\0'; i++)
        [self addKey:[[NSString alloc] initWithBytes:&keys[i] length:1 encoding:NSASCIIStringEncoding] withModifiers:modifiers];
}

- (void)addKey:(NSString *)key withModifiers:(UIKeyModifierFlags)modifiers {
    UIKeyCommand *command = [UIKeyCommand keyCommandWithInput:key
                                                modifierFlags:modifiers
                                                       action:@selector(handleKeyCommand:)];
    command.wantsPriorityOverSystemBehavior = YES;
    [_keyCommands addObject:command];
}

- (void)addFunctionKey:(NSString *)keyName withName:(NSString *)keyTitle withNormalEscapeSequence:(NSString *)normalEscapeSequence withShiftEscapeSequence:(NSString *)shiftEscapeSequence withControlEscapeSequence:(NSString *)controlEscapeSequence withAltEscapeSequence:(NSString *)altEscapeSequence {
    // A plain arrow carries no sequence: -dispatchKeyCommand: asks the terminal, which knows
    // whether application cursor mode is on.
    BOOL arrow = [keyName isEqualToString:UIKeyInputUpArrow] || [keyName isEqualToString:UIKeyInputDownArrow] ||
        [keyName isEqualToString:UIKeyInputLeftArrow] || [keyName isEqualToString:UIKeyInputRightArrow];
    // Only the modifier variants that have a sequence to send are claimed: a chord the terminal
    // claims but does nothing with never reaches anyone further up the responder chain.
    UIKeyModifierFlags modifiers[] = {0, UIKeyModifierShift, UIKeyModifierControl, UIKeyModifierAlternate};
    NSString *sequences[] = {normalEscapeSequence, shiftEscapeSequence, controlEscapeSequence, altEscapeSequence};
    for (int i = 0; i < 4; i++) {
        UIKeyCommand *command;
        if (i == 0 && arrow)
            command = [UIKeyCommand keyCommandWithInput:keyName modifierFlags:0 action:@selector(handleKeyCommand:)];
        else if (sequences[i] != nil)
            command = [UIKeyCommand commandWithTitle:@"" image:nil action:@selector(handleKeyCommand:)
                                               input:keyName modifierFlags:modifiers[i] propertyList:sequences[i]];
        else
            continue;
        command.wantsPriorityOverSystemBehavior = YES;
        [_keyCommands addObject:command];
    }
}

// Held h/j/k/l repeat, for vi movement. UIKit repeats a held key only for keys
// claimed by a UIKeyCommand, and claiming them would put them on the key-command
// path, ahead of characters typed before them (see "Keyboard input ordering").
// So the repeat is driven from the press stream: the first character of a hold
// travels the same in-order path as every other letter, and only the repeats are
// synthesised here, with UIKit's key-command timings (a 0.4 s delay, then ~0.1 s
// per repeat).
static const NSTimeInterval kKeyRepeatDelay = 0.4;
static const NSTimeInterval kKeyRepeatInterval = 0.1;

- (void)stopKeyRepeat {
    [self.keyRepeatTimer invalidate];
    self.keyRepeatTimer = nil;
    self.keyRepeatText = nil;
}

- (void)startKeyRepeatForPresses:(NSSet<UIPress *> *)presses {
    // Any new press ends the previous key's repeat, which is what a real
    // keyboard does when you roll from one key on to the next.
    [self stopKeyRepeat];
    // A key typed into a composition is the input method's, not hjkl.
    if (presses.count != 1 || self.composition != nil)
        return;
    UIKey *key = presses.anyObject.key;
    if (key == nil || key.modifierFlags != 0)
        return;
    NSString *characters = key.charactersIgnoringModifiers;
    if (characters.length != 1)
        return;
    unichar c = [characters characterAtIndex:0];
    if (c == 0 || c > 0x7f || strchr(viRepeatKeys, (char) c) == NULL)
        return;
    self.keyRepeatText = characters;
    // Repeats at kKeyRepeatInterval, with the first one held off until
    // kKeyRepeatDelay so a normal tap never produces a second character.
    __weak typeof(self) weakSelf = self;
    NSTimer *timer = [NSTimer timerWithTimeInterval:kKeyRepeatInterval repeats:YES block:^(NSTimer *t) {
        typeof(self) strongSelf = weakSelf;
        NSString *text = strongSelf.keyRepeatText;
        // The press may have opened a composition after all (a Pinyin
        // hardware keyboard turns a letter into pinyin); repeating it into the
        // guest behind the IME's back would be wrong.
        if (strongSelf == nil || text == nil || strongSelf.composition != nil) {
            [t invalidate];
            return;
        }
        // Through -insertText:, as a typed key goes (the on-screen Ctrl applies
        // too, if it happens to be armed).
        [strongSelf insertText:text];
    }];
    timer.fireDate = [NSDate dateWithTimeIntervalSinceNow:kKeyRepeatDelay];
    timer.tolerance = kKeyRepeatInterval / 4;
    // Common modes: a repeat must keep going while the scroll view is tracking,
    // which is exactly when the default mode stops servicing timers.
    [NSRunLoop.mainRunLoop addTimer:timer forMode:NSRunLoopCommonModes];
    self.keyRepeatTimer = timer;
}

- (void)pressesBegan:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
    [self startKeyRepeatForPresses:presses];
    // Reserve each press's place in the input stream before anything can
    // produce bytes for it. Skipped for presses that cannot reach the tty,
    // so they never hold the queue: a modifier on its own produces no
    // characters, and a Command chord is always somebody else's (the
    // terminal only ever acts on shift/alt/caps/control).
    self.keyEventSlot = nil;
    for (UIPress *press in presses) {
        UIKey *key = press.key;
        if (key == nil || key.characters.length == 0)
            continue;
        // Typed into an open composition: the IME takes it, and nothing
        // reaches the tty until a candidate is committed.
        if (self.composition != nil)
            continue;
        if (key.modifierFlags & UIKeyModifierCommand)
            continue;
        self.keyEventSlot = [self reserveInputSlotForInput:key.charactersIgnoringModifiers];
    }

    // Insert (Help, on Apple keyboards) has no UIKeyInput constant, so no key command: it's sent from here.
    BOOL handled = NO;
    self.immediateKeyInputDepth++;
    for (UIPress *press in presses) {
        UIKeyboardHIDUsage code = press.key.keyCode;
        if (code != UIKeyboardHIDUsageKeyboardInsert && code != UIKeyboardHIDUsageKeyboardHelp)
            continue;
        UIKeyModifierFlags modifier = press.key.modifierFlags & ~(UIKeyModifierNumericPad | UIKeyModifierAlphaShift);
        NSString *sequence = modifier == 0 ? @"\x1b[2~"
            : modifier & UIKeyModifierShift ? @"\x1b[2;2~"
            : modifier & UIKeyModifierControl ? @"\x1b[2;5~" : nil;
        if (sequence != nil) {
            [self insertRawText:sequence];
            handled = YES;
            break;
        }
    }
    self.immediateKeyInputDepth--;
    if (!handled)
        [super pressesBegan:presses withEvent:event];
}

- (void)pressesEnded:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
    [self stopKeyRepeat];
    [super pressesEnded:presses withEvent:event];
}

- (void)pressesCancelled:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
    [self stopKeyRepeat];
    [super pressesCancelled:presses withEvent:event];
}

// Cmd-Shift-K.
- (void)clearScrollback:(UIKeyCommand *)command {
    [self.terminal.webView evaluateJavaScript:@"exports.clearScrollback()" completionHandler:nil];
}

@end
