"""Regenerate the offline softmax model with Python 3, no dependencies or user data."""
import math
import re
from pathlib import Path

# Fictional English examples only. Each line is a distinct notification.
examples = [
"""call me right away
call back please this is urgent
call me now
emergency please answer
someone is hurt
there was an accident
are you safe
are you okay please answer
need help right now
i am stranded can you come
we are locked out
the alarm went off
motion at the front door
someone is at your door
door left open
water leak detected
smoke detected
urgent service interruption
fraud alert please review
card blocked suspicious transaction
was this you suspicious sign in
new login detected
security alert unusual activity
unrecognized device signed in
unauthorized payment blocked
account compromised
your ride is here
driver has arrived
waiting outside for you
i am outside
i am downstairs
here to pick you up
please pick her up
can you pick up our daughter
need you to come now
pickup moved earlier
meeting starts now
meeting starts in 5 minutes
gate closing in 10 minutes
boarding now gate changed
flight canceled
your flight was cancelled
train cancelled
last chance to board
incident production down
service outage detected
pager critical incident
production database is down
on call escalation triggered
action needed immediately
running late can you cover
are you coming we are waiting
can you get here asap
battery critically low
please approve before noon""",
"""can we meet for dinner
how about lunch later
are you free tomorrow
anytime this week
can we talk later
where are you
what should we bring
when will you get here
are you coming tonight
what time works best
please review this document
can you take a look at the draft
need your feedback
review requested
new comment on your change
your package was delivered
out for delivery today
your order shipped
order confirmed
your receipt is ready
payment received
payment failed
bill due tomorrow
your statement is available
appointment confirmed
dentist appointment tomorrow
calendar invitation
meeting moved to 3 pm
meeting rescheduled for next week
reminder about your event
invitation updated
reservation confirmed
flight check in is open
tomorrow is a holiday
let us know your preference
waiting on your response
your ticket has an update
new message
voicemail received
missed call
please send me the details
thanks i will review it
please let me know
here are the notes
the report is ready
plan changed
your refund was issued
draft ready for review
family dinner at 6
project update
weekly team update
join us for lunch
i will pick it up tomorrow
saved your file
no rush
not urgent
can you reply when free""",
"""save big on your next purchase
sale ends today
sale ends soon
flash sale now live
exclusive offers inside
save up to 50 percent
limited time offer
deal of the day
discount just for you
special promo
get a coupon
free shipping this weekend
shop now
shop our collection
buy now and save
last chance to save
big savings on your order
do not miss these deals
unlock your discount
rewards are waiting for you
redeem your reward
earn bonus points
new arrivals
trending near you
recommended for you
suggested accounts
new recommendations
popular today
you may also like
watch now
new video uploaded
new episode available
go live now
is live now
followed you
liked your photo
liked your post
reacted to your message
sent a sticker
shared a meme
sent a gif
new follower
people you may know
memories from last year
on this day
keep your streak going
you are on a streak
we miss you
come back for more
daily inspiration
newsletter
unsubscribe from this newsletter
thanks
thank you
ok
okay
cool
haha
lol
nice
got it
sounds good
great
good night
congrats
awesome"""
]

def features(text):
    words = re.findall("[a-z]+|[0-9]+", text.lower())
    return sorted(set(words + [a+"_"+b for a,b in zip(words,words[1:])]))

def train():
    rows = [(features(t),i) for i,group in enumerate(examples) for t in group.splitlines()]
    weights = {f:[0.,0.,0.] for x,_ in rows for f in x}
    for _ in range(180):
        gradients = {f:[0.,0.,0.] for f in weights}
        for x,label in rows:
            scores=[math.exp(sum(weights[f][j] for f in x)) for j in range(3)]
            for j,s in enumerate(scores):
                residual=(j==label)-s/sum(scores)
                for f in x:
                    gradients[f][j]+=residual
        for f,w in weights.items():
            for j in range(3):
                w[j]+=0.085*(gradients[f][j]-0.12*w[j])
    return {f:[round(v*100) for v in w] for f,w in weights.items()}

if __name__ == "__main__":
    out = Path(__file__).resolve().parents[2]/"app/ui/src/main/assets/attention.tsv"
    model = train()
    out.write_text("".join(f+"\t"+"\t".join(map(str,model[f]))+"\n" for f in sorted(model)))
    print(len(model),"features from",sum(len(g.splitlines()) for g in examples),"synthetic examples")
