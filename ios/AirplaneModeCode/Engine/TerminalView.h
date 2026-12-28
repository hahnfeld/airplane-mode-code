//
//  TerminalView.h
//  iSH
//
//  Created by Theodore Dubois on 11/3/17.
//

#import <UIKit/UIKit.h>
#import "Terminal.h"

// The keyboard's side (UITextInput) is in TerminalView+Private.h.
@interface TerminalView : UIView <WKScriptMessageHandler, UIScrollViewDelegate>

@property (nonatomic) BOOL canBecomeFirstResponder;

@property (nonatomic) UIKeyboardAppearance keyboardAppearance;

@property (weak) UIInputView *inputAccessoryView;
// The keys bar's ctrl: selected, it applies to the next key typed (and is then cleared).
@property (weak) UIButton *controlKey;

@property (nonatomic) Terminal *terminal;

// Applies UserPreferences' font and colors again (after a pinch changes the font size).
- (void)updateStyle;

@end
