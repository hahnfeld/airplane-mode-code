// What TerminalView's three files share: the view itself (TerminalView.m), the text input the
// keyboard and IMEs use (TerminalView+TextInput.m), and key handling (TerminalView+Keyboard.m).
#import "TerminalView.h"

@class AOKInputSlot;

@interface TerminalView () {
    // Every key command the terminal claims; -keyCommands narrows it while an
    // IME composition is open.
    NSMutableArray<UIKeyCommand *> *_keyCommands;
}

// UITextInput's, which the view keeps.
@property (nonatomic, weak) id<UITextInputDelegate> inputDelegate;
@property (nonatomic, readonly) id<UITextInputTokenizer> tokenizer;

// The IME composition (pinyin, kana, ...) not yet committed, and the
// keyboard's selection inside it. Drawn over the cursor by term.js; only the
// committed text is sent to the pty.
@property (nonatomic, copy) NSString *composition;
@property (nonatomic) NSRange compositionSelection;
// The cell the composition starts in, in the web view's coordinates, as term.js
// last reported it. It follows the cursor while nothing is being composed.
@property (nonatomic) CGRect imeCellRect;

// Key handling's state.
@property (nonatomic) NSTimer *keyRepeatTimer;
@property (nonatomic, copy) NSString *keyRepeatText;
@property (nonatomic) NSMutableArray<AOKInputSlot *> *pendingInput;
@property (nonatomic) AOKInputSlot *keyEventSlot;
@property (nonatomic) NSTimer *pendingInputTimeout;
@property (nonatomic) NSUInteger immediateKeyInputDepth;

@end

// The document the keyboard and IMEs see. UIKeyInput's three methods are key handling's.
@interface TerminalView (TextInput) <UITextInput>
// Sets the composition (nil for none) and has term.js draw it.
- (void)setComposition:(NSString *)composition selection:(NSRange)selection;
@end

@interface TerminalView (Keyboard)
- (void)insertText:(NSString *)text;
- (void)deleteBackward;
- (BOOL)hasText;
// Sends text that needs no further processing, like a function key's escape sequence.
- (void)insertRawText:(NSString *)text;
- (void)stopKeyRepeat;
// Focus is going away: sends what is already in hand, in order, and writes off
// reservations whose bytes this view will never see.
- (void)discardPendingInput;
@end
