// TerminalView's UITextInput: the document the keyboard and IMEs see, which is only the composition.
#import "TerminalView+Private.h"

// UITextInput's document, for the keyboard's purposes, is only the IME
// composition: the guest's line editor owns everything already typed, so there
// is nothing else the keyboard could usefully read or edit. Positions are UTF-16
// offsets into the composition.
@interface AOKTextPosition : UITextPosition
@property (nonatomic, readonly) NSInteger offset;
+ (instancetype)positionWithOffset:(NSInteger)offset;
@end
@implementation AOKTextPosition
+ (instancetype)positionWithOffset:(NSInteger)offset {
    AOKTextPosition *position = [self new];
    position->_offset = offset;
    return position;
}
@end

@interface AOKTextRange : UITextRange
@property (nonatomic, readonly) AOKTextPosition *startPosition;
@property (nonatomic, readonly) AOKTextPosition *endPosition;
+ (instancetype)rangeFrom:(NSInteger)start to:(NSInteger)end;
@end
@implementation AOKTextRange
+ (instancetype)rangeFrom:(NSInteger)start to:(NSInteger)end {
    AOKTextRange *range = [self new];
    range->_startPosition = [AOKTextPosition positionWithOffset:MIN(start, end)];
    range->_endPosition = [AOKTextPosition positionWithOffset:MAX(start, end)];
    return range;
}
- (UITextPosition *)start { return self.startPosition; }
- (UITextPosition *)end { return self.endPosition; }
- (BOOL)isEmpty { return self.startPosition.offset == self.endPosition.offset; }
@end

@implementation TerminalView (TextInput)

#pragma mark IME Input and Selection

- (void)setComposition:(NSString *)composition selection:(NSRange)selection {
    if (composition.length == 0)
        composition = nil;
    BOOL changed = !(composition == self.composition || [composition isEqualToString:self.composition]);
    self.composition = composition;
    self.compositionSelection = composition == nil ? NSMakeRange(0, 0) : selection;
    if (!changed || !self.terminal.loaded)
        return;
    NSData *json = [NSJSONSerialization dataWithJSONObject:composition ?: @""
                                                   options:NSJSONWritingFragmentsAllowed error:nil];
    if (json == nil)
        return;
    NSString *script = [NSString stringWithFormat:@"exports.setComposition(%@)",
                        [[NSString alloc] initWithData:json encoding:NSUTF8StringEncoding]];
    [self.terminal.webView evaluateJavaScript:script completionHandler:nil];
}

- (void)setMarkedText:(nullable NSString *)markedText selectedRange:(NSRange)selectedRange {
    [self setComposition:markedText selection:selectedRange];
}

- (void)unmarkText {
    NSString *text = self.composition;
    [self setComposition:nil selection:NSMakeRange(0, 0)];
    if (text != nil)
        [self insertText:text];
}

- (NSInteger)documentLength {
    return self.composition.length;
}

- (NSInteger)clampOffset:(NSInteger)offset {
    return MAX(0, MIN(offset, self.documentLength));
}

- (UITextRange *)markedTextRange {
    if (self.composition == nil)
        return nil;
    return [AOKTextRange rangeFrom:0 to:self.documentLength];
}

// Besides the IME, this keeps "speak selection" from failing to get the current
// selection and falling back on calling copy:.
- (UITextRange *)selectedTextRange {
    NSRange selection = self.compositionSelection;
    return [AOKTextRange rangeFrom:[self clampOffset:selection.location]
                                to:[self clampOffset:NSMaxRange(selection)]];
}

- (void)setSelectedTextRange:(UITextRange *)selectedTextRange {
    if (self.composition == nil || ![selectedTextRange isKindOfClass:AOKTextRange.class])
        return;
    AOKTextRange *range = (AOKTextRange *) selectedTextRange;
    NSInteger start = [self clampOffset:range.startPosition.offset];
    NSInteger end = [self clampOffset:range.endPosition.offset];
    self.compositionSelection = NSMakeRange(start, end - start);
}

- (NSString *)textInRange:(UITextRange *)range {
    if (![range isKindOfClass:AOKTextRange.class])
        return nil;
    AOKTextRange *r = (AOKTextRange *) range;
    NSInteger start = [self clampOffset:r.startPosition.offset];
    NSInteger end = [self clampOffset:r.endPosition.offset];
    return [self.composition ?: @"" substringWithRange:NSMakeRange(start, end - start)];
}

- (void)replaceRange:(UITextRange *)range withText:(NSString *)text {
    // The only text there is to replace is the composition, so replacing any of
    // it commits the replacement, like choosing a candidate.
    [self insertText:text];
}

- (UITextPosition *)beginningOfDocument {
    return [AOKTextPosition positionWithOffset:0];
}

- (UITextPosition *)endOfDocument {
    return [AOKTextPosition positionWithOffset:self.documentLength];
}

- (nullable UITextRange *)textRangeFromPosition:(UITextPosition *)fromPosition toPosition:(UITextPosition *)toPosition {
    if (![fromPosition isKindOfClass:AOKTextPosition.class] || ![toPosition isKindOfClass:AOKTextPosition.class])
        return nil;
    return [AOKTextRange rangeFrom:((AOKTextPosition *) fromPosition).offset
                                to:((AOKTextPosition *) toPosition).offset];
}

- (nullable UITextPosition *)positionFromPosition:(UITextPosition *)position offset:(NSInteger)offset {
    if (![position isKindOfClass:AOKTextPosition.class])
        return nil;
    NSInteger result = ((AOKTextPosition *) position).offset + offset;
    if (result < 0 || result > self.documentLength)
        return nil;
    return [AOKTextPosition positionWithOffset:result];
}

- (nullable UITextPosition *)positionFromPosition:(UITextPosition *)position inDirection:(UITextLayoutDirection)direction offset:(NSInteger)offset {
    // One line, left to right.
    switch (direction) {
        case UITextLayoutDirectionRight: return [self positionFromPosition:position offset:offset];
        case UITextLayoutDirectionLeft: return [self positionFromPosition:position offset:-offset];
        default: return nil;
    }
}

- (NSComparisonResult)comparePosition:(UITextPosition *)position toPosition:(UITextPosition *)other {
    NSInteger a = [position isKindOfClass:AOKTextPosition.class] ? ((AOKTextPosition *) position).offset : 0;
    NSInteger b = [other isKindOfClass:AOKTextPosition.class] ? ((AOKTextPosition *) other).offset : 0;
    return a < b ? NSOrderedAscending : a > b ? NSOrderedDescending : NSOrderedSame;
}

- (NSInteger)offsetFromPosition:(UITextPosition *)from toPosition:(UITextPosition *)toPosition {
    NSInteger a = [from isKindOfClass:AOKTextPosition.class] ? ((AOKTextPosition *) from).offset : 0;
    NSInteger b = [toPosition isKindOfClass:AOKTextPosition.class] ? ((AOKTextPosition *) toPosition).offset : 0;
    return b - a;
}

- (nullable UITextPosition *)positionWithinRange:(UITextRange *)range farthestInDirection:(UITextLayoutDirection)direction {
    if (direction == UITextLayoutDirectionLeft || direction == UITextLayoutDirectionUp)
        return range.start;
    return range.end;
}

- (nullable UITextRange *)characterRangeByExtendingPosition:(UITextPosition *)position inDirection:(UITextLayoutDirection)direction {
    if (![position isKindOfClass:AOKTextPosition.class])
        return nil;
    NSInteger offset = [self clampOffset:((AOKTextPosition *) position).offset];
    if (direction == UITextLayoutDirectionLeft || direction == UITextLayoutDirectionUp)
        return [AOKTextRange rangeFrom:0 to:offset];
    return [AOKTextRange rangeFrom:offset to:self.documentLength];
}

- (NSWritingDirection)baseWritingDirectionForPosition:(UITextPosition *)position inDirection:(UITextStorageDirection)direction {
    return NSWritingDirectionLeftToRight;
}
- (void)setBaseWritingDirection:(NSWritingDirection)writingDirection forRange:(UITextRange *)range {
}

#pragma mark IME Geometry

// Terminal columns the composition takes up to offset, counted as hterm's
// lib.wc lays it out in term.js: East Asian wide and fullwidth characters (and
// anything astral, which is mostly emoji and CJK extensions) take two cells.
- (NSInteger)compositionColumnsBefore:(NSInteger)offset {
    NSString *text = self.composition;
    if (text == nil || offset <= 0)
        return 0;
    __block NSInteger columns = 0;
    [text enumerateSubstringsInRange:NSMakeRange(0, MIN(offset, (NSInteger) text.length))
                             options:NSStringEnumerationByComposedCharacterSequences
                          usingBlock:^(NSString *ch, NSRange range, NSRange enclosing, BOOL *stop) {
        UTF32Char c = [ch characterAtIndex:0];
        if (CFStringIsSurrogateHighCharacter(c) && ch.length > 1)
            c = CFStringGetLongCharacterForSurrogatePair(c, [ch characterAtIndex:1]);
        BOOL wide = (c >= 0x1100 && c <= 0x115f) || (c >= 0x2e80 && c <= 0xa4cf && c != 0x303f) ||
            (c >= 0xac00 && c <= 0xd7a3) || (c >= 0xf900 && c <= 0xfaff) ||
            (c >= 0xfe30 && c <= 0xfe4f) || (c >= 0xff00 && c <= 0xff60) ||
            (c >= 0xffe0 && c <= 0xffe6) || c >= 0x10000;
        columns += wide ? 2 : 1;
    }];
    return columns;
}

// The terminal cells from offset `from` to `to` of the composition, in this
// view's coordinates. Without a composition both are 0 and this is the cursor.
- (CGRect)rectFromOffset:(NSInteger)from toOffset:(NSInteger)to {
    CGRect cell = self.imeCellRect;
    WKWebView *webView = self.terminal.webView;
    if (CGRectIsEmpty(cell) || webView == nil)
        return CGRectZero;
    NSInteger startCol = [self compositionColumnsBefore:from];
    NSInteger endCol = [self compositionColumnsBefore:to];
    CGRect rect = CGRectMake(cell.origin.x + cell.size.width * startCol, cell.origin.y,
                             cell.size.width * MAX(endCol - startCol, 0), cell.size.height);
    return [self convertRect:rect fromView:webView];
}

- (CGRect)caretRectForPosition:(UITextPosition *)position {
    NSInteger offset = [position isKindOfClass:AOKTextPosition.class] ? [self clampOffset:((AOKTextPosition *) position).offset] : 0;
    CGRect rect = [self rectFromOffset:offset toOffset:offset];
    if (rect.size.height > 0)
        rect.size.width = 2;
    return rect;
}

- (CGRect)firstRectForRange:(UITextRange *)range {
    if (![range isKindOfClass:AOKTextRange.class])
        return [self rectFromOffset:0 toOffset:self.documentLength];
    AOKTextRange *r = (AOKTextRange *) range;
    CGRect rect = [self rectFromOffset:[self clampOffset:r.startPosition.offset]
                              toOffset:[self clampOffset:r.endPosition.offset]];
    if (rect.size.height > 0 && rect.size.width == 0)
        rect.size.width = self.imeCellRect.size.width;
    return rect;
}

- (NSArray<UITextSelectionRect *> *)selectionRectsForRange:(UITextRange *)range {
    return @[];
}

- (nullable UITextPosition *)closestPositionToPoint:(CGPoint)point {
    return self.endOfDocument;
}
- (nullable UITextPosition *)closestPositionToPoint:(CGPoint)point withinRange:(UITextRange *)range {
    return range.end;
}
- (nullable UITextRange *)characterRangeAtPoint:(CGPoint)point {
    return nil;
}

// The composition is drawn by term.js in the terminal's own font and colours,
// underlined, so UIKit's attributes for it are not used.
- (NSDictionary<NSAttributedStringKey,id> *)markedTextStyle {
    return nil;
}
- (void)setMarkedTextStyle:(NSDictionary<NSAttributedStringKey,id> *)markedTextStyle {
}

- (id)insertDictationResultPlaceholder {
    return @"";
}
- (void)removeDictationResultPlaceholder:(id)placeholder willInsertResult:(BOOL)willInsertResult {
}

@end
